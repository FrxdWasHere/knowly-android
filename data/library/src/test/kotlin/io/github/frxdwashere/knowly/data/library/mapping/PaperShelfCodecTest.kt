package io.github.frxdwashere.knowly.data.library.mapping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import io.github.frxdwashere.knowly.data.library.PaperSittingSummary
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
}
