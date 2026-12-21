package io.github.frxdwashere.knowly

import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.core.navigation.AccountKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wave 4 H10/H13/M14 shell navigation regressions. */
class ShellLogicTest {

    @Test fun bottomBarOnlyOnTabRoots() {
        assertTrue(bottomBarVisible(HomeKey))
        assertTrue(bottomBarVisible(ReviewKey))
        assertTrue(bottomBarVisible(LibraryKey))
        assertTrue(bottomBarVisible(MoreKey))
        // A tab tap here could destroy a session/staged import (M14).
        assertFalse(bottomBarVisible(StudyKey("deck", "study")))
        assertFalse(bottomBarVisible(DeckDetailKey("deck")))
        assertFalse(bottomBarVisible(ImportExportKey))
        assertFalse(bottomBarVisible(null))
    }

    @Test fun selectedTabFollowsPushedDestination() {
        assertEquals(LibraryKey, selectedTabFor(DeckDetailKey("deck")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("mixed", "review")))
        assertEquals(MoreKey, selectedTabFor(ImportExportKey))
        assertEquals(HomeKey, selectedTabFor(HomeKey))
        assertEquals(HomeKey, selectedTabFor(null))
    }

    @Test fun retappingCurrentTabIsNoOp() {
        assertTrue(tabTapIsNoOp(HomeKey, HomeKey))
        assertFalse(tabTapIsNoOp(HomeKey, LibraryKey))
        assertFalse(tabTapIsNoOp(StudyKey("deck"), ReviewKey))
    }

    @Test fun duplicatePushesGuarded() {
        assertFalse(shouldPush(DeckDetailKey("a"), DeckDetailKey("a")))
        assertTrue(shouldPush(DeckDetailKey("a"), DeckDetailKey("b")))
        assertTrue(shouldPush(null, HomeKey))
    }

    @Test fun demoBannerOnlyOnVisibleHome() {
        fun visible(
            isDemo: Boolean = true,
            current: NavKey? = HomeKey,
            onboardingDone: Boolean = true,
            editingPlan: Boolean = false,
            libraryLoaded: Boolean = true,
            switchingProfile: Boolean = false,
        ) = demoBannerVisible(
            isDemo, current, onboardingDone, editingPlan, libraryLoaded, switchingProfile,
        )

        assertTrue(visible())
        // Regression: the back stack sits on HomeKey underneath
        // first-run onboarding, so the strip leaked below the panel.
        assertFalse(visible(onboardingDone = false))
        assertFalse(visible(editingPlan = true))
        // Login and other pushed destinations never get the shell strip.
        assertFalse(visible(current = AccountKey))
        assertFalse(visible(current = LibraryKey))
        assertFalse(visible(current = null))
        // Not while loading or mid profile switch, and never off-demo.
        assertFalse(visible(libraryLoaded = false))
        assertFalse(visible(switchingProfile = true))
        assertFalse(visible(isDemo = false))
    }

    @Test fun onboardingFullBleedOnlyWhenItIsTheVisibleBranch() {
        // First run and plan editing own the whole window.
        assertTrue(onboardingFullBleed(true, true, onboardingDone = false, editingPlan = false))
        assertTrue(onboardingFullBleed(true, true, onboardingDone = true, editingPlan = true))
        // Loading/error branches win over onboarding in the shell.
        assertFalse(onboardingFullBleed(false, true, onboardingDone = false, editingPlan = false))
        assertFalse(onboardingFullBleed(true, false, onboardingDone = false, editingPlan = false))
        // Normal shell once onboarding is done.
        assertFalse(onboardingFullBleed(true, true, onboardingDone = true, editingPlan = false))
    }
}
