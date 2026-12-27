package io.github.frxdwashere.knowly.core.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CloudSnapshotCodecTest {

    private val backup = """
        {"kind":"knowly-backup","version":2,
         "manifest":{"version":2,"appVersion":"0.1","createdAt":"2026-12-28T00:00:00Z",
                     "owner":"Fred","counts":{},"byteSize":0},
         "state":{"version":10,"onboardingComplete":true,
                  "decks":[{"id":"d1","title":"Bio","questions":[{"id":"q1"}]}],
                  "courses":[],"modules":[],"settings":{"displayName":"Fred","potatoMode":true,"theme":"dark"},
                  "progress":{"xp":10},"history":[{"id":"h1"}],
                  "exams":[],"examAttempts":[],
                  "__knowlyPreservedExamQuestions":[{"container":"deck","containerId":"d1","question":{"id":"qx"}}]},
         "notes":{"notebooks":[{"id":"n1"}],"pages":[{"id":"p1"}]},
         "localContent":{"restorePoints":[{"id":"r1","label":"x","createdAt":1,"deckCount":1,"cardCount":1,
                                            "data":{"decks":[],"settings":{"potatoMode":true,"theme":"light"}}}],
                         "modulePrintPages":{"m1":["page"]}},
         "avatar":"data:image/png;base64,AAA","wallpaper":null,
         "answerHistory":[{"eventId":"e1"}],
         "studySystems":{"examAttempts":[]}}
    """.trimIndent()

    private fun obj(text: String): JsonObject =
        Json.parseToJsonElement(text).jsonObject

    @Test
    fun `backup converts to web cloud snapshot shape`() {
        val cloud = obj(CloudSnapshotCodec.backupToCloud(backup))
        // Raw AppState at top level, NOT the envelope.
        assertFalse(cloud.containsKey("kind"))
        assertFalse(cloud.containsKey("state"))
        assertFalse(cloud.containsKey("manifest"))
        assertEquals("10", cloud["version"].toString())
        assertEquals(1, (cloud["decks"] as JsonArray).size)
        // CloudLocalContent + notes merged at top level (web capture).
        assertEquals(1, (cloud["restorePoints"] as JsonArray).size)
        assertTrue(cloud.containsKey("modulePrintPages"))
        assertEquals(
            1,
            ((cloud["notes"] as JsonObject)["notebooks"] as JsonArray).size,
        )
        // Unknown state fields preserved (web preserved questions).
        assertTrue(cloud.containsKey("__knowlyPreservedExamQuestions"))
        // Potato stripped from settings + restore point only.
        val settings = cloud["settings"] as JsonObject
        assertFalse(settings.containsKey("potatoMode"))
        val point = (cloud["restorePoints"] as JsonArray)[0] as JsonObject
        val pointSettings =
            ((point["data"] as JsonObject)["settings"] as JsonObject)
        assertFalse(pointSettings.containsKey("potatoMode"))
        // Android-only sections ride under the unknown top-level key.
        val sections =
            cloud[CloudSnapshotCodec.ANDROID_SECTIONS_KEY] as JsonObject
        assertTrue(sections.containsKey("answerHistory"))
        assertTrue(sections.containsKey("studySystems"))
        assertTrue(sections.containsKey("avatar"))
        assertTrue(sections.containsKey("wallpaper"))
    }

    @Test
    fun `cloud snapshot converts back to backup envelope losslessly`() {
        val cloudText = CloudSnapshotCodec.backupToCloud(backup)
        val restored = obj(
            CloudSnapshotCodec.cloudToBackup(
                cloudText, localBackupText = null,
                appVersion = "0.1", createdAtIso = "2026-12-28T01:00:00Z",
            ),
        )
        assertEquals("\"knowly-backup\"", restored["kind"].toString())
        assertEquals("2", restored["version"].toString())
        val state = restored["state"] as JsonObject
        assertEquals(1, (state["decks"] as JsonArray).size)
        assertFalse(state.containsKey("notes"))
        assertFalse(state.containsKey("restorePoints"))
        assertTrue(state.containsKey("__knowlyPreservedExamQuestions"))
        assertEquals(
            1,
            ((restored["notes"] as JsonObject)["pages"] as JsonArray).size,
        )
        val localContent = restored["localContent"] as JsonObject
        assertEquals(1, (localContent["restorePoints"] as JsonArray).size)
        assertTrue(restored.containsKey("answerHistory"))
        assertTrue(restored.containsKey("studySystems"))
        assertEquals(
            "\"data:image/png;base64,AAA\"",
            restored["avatar"].toString(),
        )
        // Manifest counts recomputed, byteSize is the true length.
        val manifest = restored["manifest"] as JsonObject
        val counts = manifest["counts"] as JsonObject
        assertEquals("1", counts["decks"].toString())
        assertEquals("1", counts["cards"].toString())
        val text = CloudSnapshotCodec.cloudToBackup(
            cloudText, null, "0.1", "2026-12-28T01:00:00Z",
        )
        assertEquals(
            text.toByteArray(Charsets.UTF_8).size.toString(),
            (obj(text)["manifest"] as JsonObject)["byteSize"].toString(),
        )
    }

    @Test
    fun `web-origin snapshot preserves local android sections and notes`() {
        // What web pushes: AppState + restorePoints/modulePrintPages
        // + notes, no Android sections key.
        val webCloud = """
            {"version":10,"decks":[{"id":"d9","title":"Web","questions":[]}],
             "courses":[],"modules":[],"settings":{"displayName":"Fred"},
             "progress":{},"history":[],"exams":[],"examAttempts":[],
             "restorePoints":[],"modulePrintPages":{},
             "notes":{"notebooks":[],"pages":[]}}
        """.trimIndent()
        val restored = obj(
            CloudSnapshotCodec.cloudToBackup(
                webCloud, localBackupText = backup,
                appVersion = "0.1", createdAtIso = "2026-12-28T01:00:00Z",
            ),
        )
        // Local Android history is not wiped by a web push.
        assertTrue(restored.containsKey("answerHistory"))
        assertTrue(restored.containsKey("studySystems"))
        // But present-but-empty web notes/restorePoints win.
        assertEquals(
            0,
            ((restored["notes"] as JsonObject)["notebooks"] as JsonArray).size,
        )
        assertEquals(
            0,
            ((restored["localContent"] as JsonObject)["restorePoints"]
                as JsonArray).size,
        )
    }

    @Test
    fun `absent notes in old snapshot keeps local notebooks`() {
        val oldCloud = """{"version":9,"decks":[],"settings":{},"history":[]}"""
        val restored = obj(
            CloudSnapshotCodec.cloudToBackup(
                oldCloud, localBackupText = backup,
                appVersion = "0.1", createdAtIso = "2026-12-28T01:00:00Z",
            ),
        )
        assertEquals(
            1,
            ((restored["notes"] as JsonObject)["notebooks"] as JsonArray).size,
        )
    }

    @Test
    fun `wrong shapes are refused in both directions`() {
        // Backup envelope where a cloud snapshot belongs.
        assertRefused {
            CloudSnapshotCodec.cloudToBackup(backup, null, "0.1", "2026-12-28T00:00:00Z")
        }
        // Cloud snapshot where a backup belongs.
        assertRefused {
            CloudSnapshotCodec.backupToCloud(
                """{"version":10,"decks":[],"notes":{"notebooks":[],"pages":[]}}""",
            )
        }
        // Future state version.
        assertRefused {
            CloudSnapshotCodec.parseAndValidateCloud(
                """{"version":11,"decks":[]}""",
            )
        }
        // Decks-less object (the empty-library trap).
        assertRefused {
            CloudSnapshotCodec.parseAndValidateCloud("""{"version":10}""")
        }
        // Damaged notes.
        assertRefused {
            CloudSnapshotCodec.parseAndValidateCloud(
                """{"version":10,"decks":[],"notes":{"notebooks":[]}}""",
            )
        }
    }

    @Test
    fun `canonical hash ignores key order and number form`() {
        val a = """{"version":10,"decks":[],"progress":{"xp":1.0,"level":1e2}}"""
        val b = """{"progress":{"level":100,"xp":1},"decks":[],"version":10}"""
        assertEquals(
            CloudSnapshotCodec.canonicalHash(a),
            CloudSnapshotCodec.canonicalHash(b),
        )
        val c = """{"version":10,"decks":[],"progress":{"xp":2,"level":100}}"""
        assertFalse(
            CloudSnapshotCodec.canonicalHash(a) ==
                CloudSnapshotCodec.canonicalHash(c),
        )
    }

    @Test
    fun `empty and counts mirror web guards`() {
        val empty = obj(
            """{"version":10,"decks":[],"courses":[],"settings":{"displayName":"F"},
                "progress":{"xp":5},"notes":{"notebooks":[],"pages":[]},
                "restorePoints":[],"modulePrintPages":{}}""",
        )
        assertTrue(CloudSnapshotCodec.isEffectivelyEmpty(empty))
        val cloud = obj(CloudSnapshotCodec.backupToCloud(backup))
        assertFalse(CloudSnapshotCodec.isEffectivelyEmpty(cloud))
        val counts = CloudSnapshotCodec.countsOf(cloud)
        assertEquals(1, counts.decks)
        assertEquals(1, counts.cards)
        assertEquals(1, counts.sessions)
        assertEquals(1, counts.notebooks)
        assertTrue(counts.items >= 5)
    }

    private fun assertRefused(block: () -> Unit) {
        try {
            block()
            fail("expected SnapshotException")
        } catch (expected: CloudSnapshotCodec.SnapshotException) {
            // expected
        }
    }
}
