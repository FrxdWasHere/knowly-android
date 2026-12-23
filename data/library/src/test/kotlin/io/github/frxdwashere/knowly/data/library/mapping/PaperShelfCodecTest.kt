package io.github.frxdwashere.knowly.data.library.mapping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperShelfCodecTest {

    private val blob = """
        [
          {"id":"p1","title":"Bio Mock","createdAt":1000,
           "options":{"mode":"exam"},"questions":[{"id":"q1"},{"id":"q2"}],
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
}
