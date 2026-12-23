package io.github.frxdwashere.knowly.data.library.mapping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import io.github.frxdwashere.knowly.data.library.PaperSittingSummary
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.PaperExamGradeQuestion
import io.github.frxdwashere.knowly.data.library.PaperPrintConfig
import org.junit.Test

class PaperShelfCodecTest {

    private val blob = """
        [
          {"id":"p1","title":"Bio Mock","createdAt":1000,
           "options":{"mode":"exam","subject":"Biology"},"questions":[{"id":"q1"},{"id":"q2"}],
           "deckIds":["d1"],"labelIds":["l1","l1"],
           "sittings":[
             {"id":"s1","takenAt":2000,"score":3,"total":5,
              "percentage":60,"minutes":20},
             {"id":"s2","takenAt":3000,"score":4,"total":5,
              "percentage":80.5}
           ],
           "futureField":{"keep":true}},
          {"id":"p2","title":"Chem Mock","createdAt":5000,
           "options":{},"questions":[],"sittings":[]},
          {"title":"no id"},
          "junk",
          {"id":"p1","title":"duplicate","createdAt":9000,
           "questions":[],"sittings":[]}
        ]
    """.trimIndent()

    @Test
    fun summariesProjectAndSortNewestFirst() {
        val papers = PaperShelfCodec.summaries(blob)
        assertEquals(listOf("p2", "p1"), papers.map { it.id })
        val bio = papers[1]
        assertEquals("Bio Mock", bio.title)
        assertEquals(1000L, bio.createdAtMs)
        assertEquals(2, bio.questionCount)
        assertEquals(2, bio.sittingCount)
        assertEquals(80.5, bio.bestPercentage!!, 0.0)
        assertEquals(listOf("l1"), bio.labelIds)
        assertNull(papers[0].bestPercentage)
        assertEquals(emptyList<String>(), papers[0].labelIds)
    }

    @Test
    fun summariesFailSoftOnCorruptBlob() {
        assertEquals(
            emptyList<Any>(), PaperShelfCodec.summaries(null),
        )
        assertEquals(
            emptyList<Any>(), PaperShelfCodec.summaries("{nope"),
        )
        assertEquals(
            emptyList<Any>(), PaperShelfCodec.summaries("{}"),
        )
    }

    @Test
    fun withLabelIdsRewritesOnlyThatPaper() {
        val next = PaperShelfCodec.withLabelIds(
            blob, "p2", listOf("l2", "l2", "l3"),
        )!!
        val papers = PaperShelfCodec.summaries(next)
        assertEquals(
            listOf("l2", "l3"),
            papers.first { it.id == "p2" }.labelIds,
        )
        assertEquals(
            listOf("l1"),
            papers.first { it.id == "p1" }.labelIds,
        )
        // Untouched fields survive verbatim for web round-trip.
        assertTrue(next.contains("\"futureField\""))
        assertTrue(next.contains("\"deckIds\""))
        assertTrue(next.contains("\"percentage\":80.5"))
    }

    @Test
    fun withLabelIdsEmptyRemovesKey() {
        val next = PaperShelfCodec.withLabelIds(
            blob, "p1", emptyList(),
        )!!
        assertFalse(
            PaperShelfCodec.summaries(next)
                .first { it.id == "p1" }.labelIds.isNotEmpty(),
        )
        // p2 never had the key; p1's is gone entirely.
        assertFalse(next.contains("\"labelIds\""))
    }

    @Test
    fun withLabelIdsRefusesMissingOrCorrupt() {
        assertNull(
            PaperShelfCodec.withLabelIds(blob, "nope", listOf("l1")),
        )
        assertNull(
            PaperShelfCodec.withLabelIds("{nope", "p1", listOf("l1")),
        )
        assertNull(
            PaperShelfCodec.withLabelIds("{}", "p1", listOf("l1")),
        )
    }

    @Test
    fun summariesProjectSittingsNewestFirst() {
        val bio = PaperShelfCodec.summaries(blob)
            .first { it.id == "p1" }
        assertEquals("Biology", bio.subject)
        assertEquals(
            listOf("s2", "s1"), bio.sittings.map { it.id },
        )
        assertEquals(3, bio.sittings[1].score)
        assertEquals(20, bio.sittings[1].minutes)
        assertNull(bio.sittings[0].minutes)
    }

    @Test
    fun withSittingAppendsWebShapePreservingFields() {
        val next = PaperShelfCodec.withSitting(
            blob, "p2",
            PaperSittingSummary(
                id = "s9", takenAtMs = 7000, score = 1,
                total = 2, percentage = 50.0,
                minutes = 12, notes = "  graphs  ",
            ),
        )!!
        val chem = PaperShelfCodec.summaries(next)
            .first { it.id == "p2" }
        assertEquals(1, chem.sittingCount)
        assertEquals("graphs", chem.sittings[0].notes)
        assertTrue(next.contains("\"futureField\""))
        assertTrue(next.contains("\"percentage\":50"))
        // Optional fields omitted when absent, like web.
        val bare = PaperShelfCodec.withSitting(
            blob, "p2",
            PaperSittingSummary(
                id = "s8", takenAtMs = 8000, score = 0,
                total = 2, percentage = 0.0,
            ),
        )!!
        assertFalse(bare.contains("\"minutes\":12"))
        assertFalse(bare.contains("\"notes\""))
    }

    @Test
    fun withSittingRefusesMissingOrCorrupt() {
        val sitting = PaperSittingSummary(id = "s9")
        assertNull(
            PaperShelfCodec.withSitting(blob, "nope", sitting),
        )
        assertNull(
            PaperShelfCodec.withSitting("{nope", "p1", sitting),
        )
        // Present-but-not-an-array sittings is never clobbered.
        val damaged =
            "[{\"id\":\"p1\",\"questions\":[],\"sittings\":{}}]"
        assertNull(
            PaperShelfCodec.withSitting(damaged, "p1", sitting),
        )
        // Missing sittings key is created.
        val bare = "[{\"id\":\"p1\",\"questions\":[]}]"
        assertEquals(
            1,
            PaperShelfCodec.summaries(
                PaperShelfCodec.withSitting(bare, "p1", sitting)!!,
            )[0].sittingCount,
        )
    }

    @Test
    fun withoutSittingAndWithoutPaper() {
        val next = PaperShelfCodec.withoutSitting(
            blob, "p1", "s1",
        )!!
        assertEquals(
            listOf("s2"),
            PaperShelfCodec.summaries(next)
                .first { it.id == "p1" }.sittings.map { it.id },
        )
        assertNull(
            PaperShelfCodec.withoutSitting(blob, "p1", "nope"),
        )
        assertNull(
            PaperShelfCodec.withoutSitting("{nope", "p1", "s1"),
        )
        val gone = PaperShelfCodec.withoutPaper(blob, "p1")!!
        assertEquals(
            listOf("p2"),
            PaperShelfCodec.summaries(gone).map { it.id },
        )
        // Corrupt siblings survive a delete verbatim.
        assertTrue(gone.contains("\"junk\""))
        assertNull(PaperShelfCodec.withoutPaper(blob, "nope"))
        assertNull(PaperShelfCodec.withoutPaper("{}", "p1"))
    }

    @Test
    fun questionCountReadsSnapshot() {
        assertEquals(2, PaperShelfCodec.questionCount(blob, "p1"))
        assertEquals(0, PaperShelfCodec.questionCount(blob, "p2"))
        assertNull(PaperShelfCodec.questionCount(blob, "nope"))
        assertNull(PaperShelfCodec.questionCount("{nope", "p1"))
    }

    private val snapshotBlob = """
        [
          {"id":"p1","title":"Bio Mock","createdAt":1000,
           "options":{"title":"Bio Mock","subject":"Biology",
             "columns":2,"spacing":"compact","paper":"legal",
             "orientation":"landscape","theme":"ocean",
             "showPoints":false,"pointsPerQuestion":2,
             "margins":{"top":10,"right":11,"bottom":12,"left":13},
             "customPaper":{"width":8.5,"height":11,"unit":"in"}},
           "questions":[
             {"id":"q1","type":"multiple-choice","question":"Pick?",
              "answer":"a","options":["a","b"],"difficulty":"easy"},
             {"id":"q2","type":"computation","question":"6 * 7?",
              "answer":"42","numeric":{"value":42,"tolerance":0.5}},
             {"id":"q3","type":"true-false","question":"Sky blue?",
              "answer":"true"}
           ],
           "deckIds":["d1"],"sittings":[]}
        ]
    """.trimIndent()

    @Test
    fun snapshotDecodesNativeAndExamGradeInOrder() {
        val paper = PaperShelfCodec.snapshot(snapshotBlob, "p1")!!
        assertEquals("Bio Mock", paper.title)
        assertEquals(listOf("q1", "q3"), paper.questions.map {
            it.id.value
        })
        assertEquals(1, paper.examGrade.size)
        assertEquals("q2", paper.examGrade[0].question.id)
        assertEquals(1, paper.examGrade[0].position)
        assertEquals(
            ExamQuestionType.COMPUTATION,
            paper.examGrade[0].question.type,
        )
        assertEquals(listOf("d1"), paper.deckIds)
        val config = paper.config
        assertEquals("Biology", config.subject)
        assertEquals(2, config.columns)
        assertEquals("compact", config.spacing)
        assertEquals("legal", config.paperSize)
        assertEquals("landscape", config.orientation)
        assertEquals("ocean", config.themeId)
        assertEquals(false, config.showPoints)
        assertEquals(2.0, config.pointsPerQuestion, 0.0)
        assertEquals(10.0, config.marginTopMm, 0.0)
        assertEquals(13.0, config.marginLeftMm, 0.0)
        assertEquals(8.5, config.customWidth, 0.0)
        assertEquals("in", config.customUnit)
    }

    @Test
    fun snapshotFailsClosedOnUndecodableQuestion() {
        val broken = snapshotBlob.replace(
            "\"numeric\":{\"value\":42,\"tolerance\":0.5}",
            "\"numeric\":null",
        )
        assertNull(PaperShelfCodec.snapshot(broken, "p1"))
        assertNull(PaperShelfCodec.snapshot(snapshotBlob, "nope"))
        assertNull(PaperShelfCodec.snapshot("{nope", "p1"))
        assertNull(PaperShelfCodec.snapshot(null, "p1"))
    }

    @Test
    fun withNewPaperAppendsAndRoundTrips() {
        val questions = listOf(
            Question(
                id = QuestionId("q1"),
                type = QuestionType.MULTIPLE_CHOICE,
                question = "Pick?",
                answer = "a",
                options = listOf("a", "b"),
            ),
            Question(
                id = QuestionId("q3"),
                type = QuestionType.TRUE_FALSE,
                question = "Sky blue?",
                answer = "true",
            ),
        )
        val examGrade = listOf(
            PaperExamGradeQuestion(
                question = ExamQuestion(
                    id = "q2",
                    type = ExamQuestionType.COMPUTATION,
                    question = "6 * 7?",
                    answer = "42",
                ),
                rawJson = "{\"id\":\"q2\",\"type\":" +
                    "\"computation\",\"question\":\"6 * 7?\"," +
                    "\"answer\":\"42\",\"numeric\":" +
                    "{\"value\":42,\"tolerance\":0.5}}",
                position = 1,
            ),
        )
        val next = PaperShelfCodec.withNewPaper(
            blobJson = snapshotBlob,
            paperId = "p-new",
            title = "Chem Mock",
            createdAtMs = 9000,
            config = PaperPrintConfig(
                title = "Chem Mock", subject = "Chemistry",
                columns = 2,
            ),
            questions = questions,
            examGrade = examGrade,
            deckIds = listOf("d9", "d9"),
        )!!
        // Existing paper untouched; new one summarises + reprints.
        val summaries = PaperShelfCodec.summaries(next)
        assertEquals(listOf("p-new", "p1"), summaries.map { it.id })
        assertEquals(3, summaries[0].questionCount)
        assertEquals(0, summaries[0].sittingCount)
        val paper = PaperShelfCodec.snapshot(next, "p-new")!!
        assertEquals(listOf("q1", "q3"), paper.questions.map {
            it.id.value
        })
        assertEquals(1, paper.examGrade[0].position)
        assertEquals("Chemistry", paper.config.subject)
        assertEquals(2, paper.config.columns)
        assertEquals(listOf("d9"), paper.deckIds)
        assertTrue(next.contains("\"sittings\":[]"))
    }

    @Test
    fun withNewPaperStartsFreshShelfAndRefusesCorrupt() {
        val question = Question(
            id = QuestionId("q1"),
            type = QuestionType.FLASHCARD,
            question = "Front",
            answer = "Back",
        )
        val fresh = PaperShelfCodec.withNewPaper(
            blobJson = null,
            paperId = "p1",
            title = "First",
            createdAtMs = 1,
            config = PaperPrintConfig(title = "First"),
            questions = listOf(question),
            examGrade = emptyList(),
            deckIds = emptyList(),
        )!!
        assertEquals(
            listOf("p1"),
            PaperShelfCodec.summaries(fresh).map { it.id },
        )
        // Corrupt blob, empty pool, duplicate id, raw-less
        // exam-grade: refuse, write nothing.
        assertNull(
            PaperShelfCodec.withNewPaper(
                "{nope", "p2", "X", 2, PaperPrintConfig(),
                listOf(question), emptyList(), emptyList(),
            ),
        )
        assertNull(
            PaperShelfCodec.withNewPaper(
                null, "p2", "X", 2, PaperPrintConfig(),
                emptyList(), emptyList(), emptyList(),
            ),
        )
        assertNull(
            PaperShelfCodec.withNewPaper(
                fresh, "p1", "X", 2, PaperPrintConfig(),
                listOf(question), emptyList(), emptyList(),
            ),
        )
        assertNull(
            PaperShelfCodec.withNewPaper(
                null, "p2", "X", 2, PaperPrintConfig(),
                listOf(question),
                listOf(
                    PaperExamGradeQuestion(
                        question = ExamQuestion(
                            id = "qx",
                            type = ExamQuestionType.ESSAY,
                            question = "Discuss.",
                        ),
                        rawJson = "",
                        position = 0,
                    ),
                ),
                emptyList(),
            ),
        )
    }
}
