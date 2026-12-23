package io.github.frxdwashere.knowly.data.library.mapping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Web PR #122 (Phase 7 bug sweep) corrupt-state repair, Android terms:
 * progress numbers clamp instead of persisting, concept accuracy can
 * never exceed 100%, legacy "__nightowl" studyDays flags are honoured
 * (and never counted as days), and SRS ease clamps to the scheduler
 * band. Merge-notes / split-partition have no Android deck-tools
 * surface yet (see docs/WEB-PARITY.md); the merges that do exist
 * (import preservation, Keep both) already carry notes.
 */
class Web122CorruptStateTest {

    @Test fun corruptProgressClampsInsteadOfPersisting() {
        val progress = progressFromJson(
            parseJsonObjectOrNull(
                """
                {"xp":-500,"totalAnswered":-3,"streak":-1,"bestAccuracy":250,
                 "studyDays":{"2026-12-23":-4,"2026-12-22":7,"__nightowl":1},
                 "conceptStats":{"cells":{"correct":9,"total":4},
                                 "atoms":{"correct":-2,"total":-1}}}
                """.trimIndent(),
            ),
        )
        assertEquals(0L, progress.xp)
        assertEquals(0, progress.totalAnswered)
        assertEquals(0, progress.streak)
        assertEquals(100.0, progress.bestAccuracy, 0.0)
        assertEquals(mapOf("2026-12-23" to 0, "2026-12-22" to 7), progress.studyDays)
        assertTrue(progress.nightOwl)
        assertEquals(4, progress.conceptStats["cells"]!!.correct)
        assertEquals(4, progress.conceptStats["cells"]!!.total)
        assertEquals(0, progress.conceptStats["atoms"]!!.correct)
        assertEquals(0, progress.conceptStats["atoms"]!!.total)
    }

    @Test fun srsEaseClampsToSchedulerBand() {
        val raw = parseJsonObjectOrNull(
            """
            {"srs":{"q1":{"ease":100,"interval":1,"due":0,"reps":1},
                    "q2":{"ease":0.1,"interval":-4,"due":-9,"reps":-2},
                    "q3":{"ease":"high"}},
             "notes":{"q1":"keep me","q2":{"not":"a string"}},
             "masteredIds":["q1","q1"],"bookmarks":["q1","q1"]}
            """.trimIndent(),
        )!!
        val cards = backupDeckSrsCards("deck-1", raw).associateBy { it.questionId }
        assertEquals(3.0, cards["q1"]!!.ease, 0.0)
        assertEquals("keep me", cards["q1"]!!.note)
        assertTrue(cards["q1"]!!.mastered)
        assertTrue(cards["q1"]!!.bookmarked)
        assertEquals(1.3, cards["q2"]!!.ease, 0.0)
        assertEquals(0.0, cards["q2"]!!.intervalDays, 0.0)
        assertEquals(0L, cards["q2"]!!.dueAtMs)
        assertEquals(0, cards["q2"]!!.reps)
        assertNull(cards["q2"]!!.note)
        assertEquals(2.5, cards["q3"]!!.ease, 0.0)
    }
}
