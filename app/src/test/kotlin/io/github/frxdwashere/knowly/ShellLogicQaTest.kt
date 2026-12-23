package io.github.frxdwashere.knowly

import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.core.navigation.AccountKey
import io.github.frxdwashere.knowly.core.navigation.CreateKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.ExamPaperKey
import io.github.frxdwashere.knowly.core.navigation.ExamPracticeKey
import io.github.frxdwashere.knowly.core.navigation.ExamsKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.NotebookEditorKey
import io.github.frxdwashere.knowly.core.navigation.NotebooksKey
import io.github.frxdwashere.knowly.core.navigation.PrintKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.SocialKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey
import io.github.frxdwashere.knowly.core.navigation.StudySystemsKey
import io.github.frxdwashere.knowly.feature.reader.ReaderAssessmentKey
import io.github.frxdwashere.knowly.feature.reader.ReaderCheatSheetKey
import io.github.frxdwashere.knowly.feature.reader.ReaderCourseKey
import io.github.frxdwashere.knowly.feature.reader.ReaderLessonKey
import io.github.frxdwashere.knowly.feature.reader.ReaderLibraryKey
import io.github.frxdwashere.knowly.feature.reader.ReaderModuleKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA control proof (CONTROL-QA-MATRIX §2, SH-01..SH-04): exhaustive
 * destination table for the shell decisions behind the bottom
 * bar. Complements ShellLogicTest's spot checks with every key ×
 * decision; the bar's rendering/tapping is covered by
 * BottomBarTest / ShellNavigationTest.
 */
class ShellLogicQaTest {

    private val roots: List<NavKey> =
        listOf(HomeKey, ReviewKey, LibraryKey, ImportExportKey, MoreKey)
    // Every non-root NavKey in the repo (core:navigation +
    // feature:reader). A new destination must be added here: the
    // bottom bar must stay hidden on all of them (a bar tap could
    // destroy an in-progress session/sitting), and selectedTabFor
    // must map each to its owning root.
    private val pushed: List<NavKey> = listOf(
        DeckDetailKey("deck-1"),
        StudyKey("deck-1", "study"),
        StudyKey("mixed", "review"),
        CreateKey(),
        StudySystemsKey(),
        NotebooksKey,
        NotebookEditorKey("notebook-1"),
        PrintKey(),
        AccountKey,
        SocialKey,
        ExamsKey,
        ExamPaperKey("exam-1"),
        ExamPracticeKey(container = "deck", containerId = "deck-1"),
        ReaderLibraryKey,
        ReaderCourseKey("course-1"),
        ReaderLessonKey("course-1", "lesson-1"),
        ReaderModuleKey("module-1"),
        ReaderCheatSheetKey("sheet-1"),
        ReaderAssessmentKey("course-1", "assessment-1"),
    )

    @Test fun bottomBarVisibleExactlyOnTheFiveRoots() {
        roots.forEach {
            assertTrue("bottom bar on $it", bottomBarVisible(it))
        }
        pushed.forEach {
            assertFalse("no bottom bar on $it", bottomBarVisible(it))
        }
        assertFalse(bottomBarVisible(null))
        // bottomBarVisible is defined as isTabRoot; pin that they
        // agree for every destination so the two can never drift.
        (roots + pushed + listOf(null)).forEach {
            assertEquals(
                "agree on $it", isTabRoot(it), bottomBarVisible(it),
            )
        }
    }

    @Test fun selectedTabForEveryDestination() {
        assertEquals(HomeKey, selectedTabFor(HomeKey))
        assertEquals(ReviewKey, selectedTabFor(ReviewKey))
        assertEquals(LibraryKey, selectedTabFor(LibraryKey))
        assertEquals(ImportExportKey, selectedTabFor(ImportExportKey))
        assertEquals(MoreKey, selectedTabFor(MoreKey))
        // Pushed screens highlight their owning tab.
        assertEquals(LibraryKey, selectedTabFor(DeckDetailKey("any")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("any", "study")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("mixed", "review")))
        assertEquals(ReviewKey, selectedTabFor(StudySystemsKey()))
        assertEquals(LibraryKey, selectedTabFor(CreateKey()))
        assertEquals(LibraryKey, selectedTabFor(NotebooksKey))
        assertEquals(LibraryKey, selectedTabFor(NotebookEditorKey("any")))
        assertEquals(LibraryKey, selectedTabFor(PrintKey()))
        assertEquals(LibraryKey, selectedTabFor(ExamsKey))
        assertEquals(LibraryKey, selectedTabFor(ExamPaperKey("any")))
        assertEquals(MoreKey, selectedTabFor(AccountKey))
        assertEquals(MoreKey, selectedTabFor(SocialKey))
        assertEquals(
            LibraryKey,
            selectedTabFor(
                ExamPracticeKey(container = "deck", containerId = "d"),
            ),
        )
        // Every Reader destination is Library-owned.
        for (reader in listOf<NavKey>(
            ReaderLibraryKey,
            ReaderCourseKey("any"),
            ReaderLessonKey("any", "any"),
            ReaderModuleKey("any"),
            ReaderCheatSheetKey("any"),
            ReaderAssessmentKey("any", "any"),
        )) {
            assertEquals("owning tab of $reader", LibraryKey,
                selectedTabFor(reader))
        }
        // Unknown/empty stack falls back to Home, never crashes.
        assertEquals(HomeKey, selectedTabFor(null))
    }

    @Test fun selectedTabIsAlwaysARoot() {
        (roots + pushed + listOf(null)).forEach {
            assertTrue("selected tab for $it is a root", selectedTabFor(it) in roots)
        }
    }

    @Test fun tabTapNoOpOnlyForTheCurrentRoot() {
        for (current in roots) {
            for (tapped in roots) {
                assertEquals(
                    "current=$current tapped=$tapped",
                    current == tapped,
                    tabTapIsNoOp(current, tapped),
                )
            }
        }
        // From a pushed screen a tab tap is never a no-op (the bar is
        // hidden there, but the decision must stay safe if reached).
        for (current in pushed) {
            for (tapped in roots) {
                assertFalse(tabTapIsNoOp(current, tapped))
            }
        }
        assertFalse(tabTapIsNoOp(null, HomeKey))
    }

    @Test fun shouldPushGuardsOnlyExactDuplicates() {
        assertFalse(shouldPush(HomeKey, HomeKey))
        assertFalse(shouldPush(ImportExportKey, ImportExportKey))
        assertFalse(shouldPush(StudyKey("d", "review"), StudyKey("d", "review")))
        // Same deck in another mode, or another deck, is a real push.
        assertTrue(shouldPush(StudyKey("d", "study"), StudyKey("d", "review")))
        assertTrue(shouldPush(DeckDetailKey("a"), DeckDetailKey("b")))
        assertTrue(shouldPush(DeckDetailKey("a"), StudyKey("a", "study")))
        assertTrue(shouldPush(null, DeckDetailKey("a")))
    }
}
