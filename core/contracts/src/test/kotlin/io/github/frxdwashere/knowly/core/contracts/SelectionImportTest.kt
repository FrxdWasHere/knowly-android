package io.github.frxdwashere.knowly.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Web multi-select bulk export envelope (PR #97):
 * `{"format":"knowly-selection-export","kind":"deck","items":[…]}`.
 * All-or-nothing like every other import file.
 */
class SelectionImportTest {

    private val deckA = """
        {"title":"Agham","subject":"Science","questions":[
          {"id":"q1","type":"flashcard","question":"Simbolo ng tubig?",
           "answer":"H2O"}]}
    """.trimIndent()

    private val deckB = """
        {"title":"Math","subject":"Maths","questions":[
          {"id":"q1","type":"flashcard","question":"2+2?","answer":"4"}]}
    """.trimIndent()

    @Test fun deckSelectionImportsEveryItem() {
        val result = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"deck",
                "items":[$deckA,$deckB]}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.SELECTION, result.kind)
        assertEquals("deck", result.selectionKind)
        assertEquals(2, result.items.size)
        assertEquals("Agham", result.items[0].deck!!.title)
        assertEquals("Math", result.items[1].deck!!.title)
    }

    @Test fun storedShapeWebDeckImportsWithoutProgress() {
        // exportableDeck shape: identity/progress/private keys ride
        // along; they must be dropped with a warning, not error.
        val stored = """
            {"id":"deck-1","title":"Agham","subject":"Science",
             "color":"#f00","tags":[],"labelIds":[],"createdAt":1,
             "favorite":false,"masteredIds":[],"bookmarks":[],
             "notes":{},"suspended":[],"linkedModuleIds":[],
             "questions":[
               {"id":"q1","type":"flashcard",
                "question":"Simbolo ng tubig?","answer":"H2O",
                "difficulty":"easy"}]}
        """.trimIndent()
        val result = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"deck",
                "items":[$stored]}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals("Agham", result.items[0].deck!!.title)
        assertTrue(result.report.warnings.isNotEmpty())
    }

    @Test fun invalidItemFailsWholeSelection() {
        val bad = """{"title":"Bad","questions":[{"type":"nope"}]}"""
        val result = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"deck",
                "items":[$deckA,$bad]}""",
        )
        assertFalse(result.isValid)
        assertTrue(result.items.isEmpty())
        assertTrue(
            result.report.errors.any { it.path.startsWith("$.items[1]") },
        )
    }

    @Test fun cheatSheetSelectionImports() {
        val sheet = """
            {"title":"Bio sheet","subject":"Biology",
             "sections":[
               {"title":"Cells","points":[{"text":"Mitochondria make ATP."}]}
             ]}
        """.trimIndent()
        val result = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"cheat-sheet",
                "items":[$sheet]}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(1, result.items.size)
        assertEquals("Bio sheet", result.items[0].cheatSheet!!.title)
    }

    @Test fun notebookSelectionIsHonestError() {
        val result = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"notebook",
                "items":[{"format":"knowly-notebook"}]}""",
        )
        assertFalse(result.isValid)
        assertTrue(
            result.report.errors.any {
                it.code == ContractCodes.UNKNOWN_IMPORT_KIND &&
                    it.path == "$.kind"
            },
        )
    }

    @Test fun emptyItemsAndUnknownFieldAreErrors() {
        val empty = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"deck",
                "items":[]}""",
        )
        assertFalse(empty.isValid)

        val extra = StrictImportParser.parse(
            """{"format":"knowly-selection-export","kind":"deck",
                "items":[$deckA],"surprise":true}""",
        )
        assertFalse(extra.isValid)
        assertTrue(
            extra.report.errors.any {
                it.code == ContractCodes.UNKNOWN_FIELD
            },
        )
    }
}
