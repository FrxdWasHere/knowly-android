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

    @Test fun sidebarOnlyOnTabRoots() {
        assertTrue(sidebarVisible(HomeKey))
        assertTrue(sidebarVisible(ReviewKey))
        assertTrue(sidebarVisible(LibraryKey))
        // Import is its own sidebar root, never buried in Library/More.
        assertTrue(sidebarVisible(ImportExportKey))
        assertTrue(sidebarVisible(MoreKey))
        // A sidebar tap here could destroy a session (M14).
        assertFalse(sidebarVisible(StudyKey("deck", "study")))
        assertFalse(sidebarVisible(DeckDetailKey("deck")))
        assertFalse(sidebarVisible(null))
    }

    @Test fun selectedTabFollowsPushedDestination() {
        assertEquals(LibraryKey, selectedTabFor(DeckDetailKey("deck")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("mixed", "review")))
        // Import highlights itself, not More.
        assertEquals(ImportExportKey, selectedTabFor(ImportExportKey))
        assertEquals(HomeKey, selectedTabFor(HomeKey))
        assertEquals(HomeKey, selectedTabFor(null))
    }

    @Test fun sidebarModeAdaptsToWidthAndUserToggle() {
        // Defaults: rail on phones/medium, expanded on wide windows.
        assertEquals(SidebarMode.RAIL, sidebarMode(360, null))
        assertEquals(SidebarMode.RAIL, sidebarMode(599, null))
        assertEquals(SidebarMode.RAIL, sidebarMode(839, null))
        assertEquals(SidebarMode.EXPANDED, sidebarMode(840, null))
        assertEquals(SidebarMode.EXPANDED, sidebarMode(1280, null))
        // The user's toggle wins over the width default at any size.
        assertEquals(SidebarMode.EXPANDED, sidebarMode(360, true))
        assertEquals(SidebarMode.RAIL, sidebarMode(1280, false))
    }

    @Test fun expandedSidebarOverlaysOnlyCompactWindows() {
        assertTrue(sidebarOverlaysContent(360, SidebarMode.EXPANDED))
        assertTrue(sidebarOverlaysContent(599, SidebarMode.EXPANDED))
        assertFalse(sidebarOverlaysContent(600, SidebarMode.EXPANDED))
        assertFalse(sidebarOverlaysContent(840, SidebarMode.EXPANDED))
        assertFalse(sidebarOverlaysContent(360, SidebarMode.RAIL))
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

    @Test fun entryDestinationFollowsFredsRuling() {
        // Login page first: no choice yet, onboarding not done.
        assertEquals(
            EntryDestination.LOGIN,
            entryDestination(EntryChoice.NONE, onboardingDone = false, editingPlan = false),
        )
        // Upgrade path: onboarded before the ruling, no choice stored
        // — never thrown back to a login page.
        assertEquals(
            EntryDestination.DASHBOARD,
            entryDestination(EntryChoice.NONE, onboardingDone = true, editingPlan = false),
        )
        // New account / local / demo: onboarding, then dashboard.
        for (choice in listOf(
            EntryChoice.NEW_ACCOUNT, EntryChoice.LOCAL, EntryChoice.DEMO,
        )) {
            assertEquals(
                "$choice before onboarding",
                EntryDestination.ONBOARDING,
                entryDestination(choice, onboardingDone = false, editingPlan = false),
            )
            assertEquals(
                "$choice after onboarding",
                EntryDestination.DASHBOARD,
                entryDestination(choice, onboardingDone = true, editingPlan = false),
            )
        }
        // Existing account: straight to dashboard, onboarding or not.
        assertEquals(
            EntryDestination.DASHBOARD,
            entryDestination(
                EntryChoice.EXISTING_ACCOUNT,
                onboardingDone = false,
                editingPlan = false,
            ),
        )
        // Signed out: login first again, onboarding history or not.
        assertEquals(
            EntryDestination.LOGIN,
            entryDestination(
                EntryChoice.SIGNED_OUT,
                onboardingDone = true,
                editingPlan = false,
            ),
        )
        // Plan editing re-opens onboarding from Settings regardless.
        assertEquals(
            EntryDestination.ONBOARDING,
            entryDestination(EntryChoice.LOCAL, onboardingDone = true, editingPlan = true),
        )
        assertEquals(
            EntryDestination.ONBOARDING,
            entryDestination(
                EntryChoice.EXISTING_ACCOUNT,
                onboardingDone = true,
                editingPlan = true,
            ),
        )
    }

    @Test fun entryChoiceStoredRoundTrip() {
        for (choice in EntryChoice.entries) {
            assertEquals(choice, EntryChoice.fromStored(choice.stored))
        }
        // Corrupt/unknown stored values mean "no choice": login first.
        assertEquals(EntryChoice.NONE, EntryChoice.fromStored("account"))
        assertEquals(EntryChoice.NONE, EntryChoice.fromStored(""))
    }

    @Test fun demoBannerOnlyOnVisibleHome() {
        fun visible(
            isDemo: Boolean = true,
            current: NavKey? = HomeKey,
            destination: EntryDestination = EntryDestination.DASHBOARD,
            libraryLoaded: Boolean = true,
            switchingProfile: Boolean = false,
        ) = demoBannerVisible(
            isDemo, current, destination, libraryLoaded, switchingProfile,
        )

        assertTrue(visible())
        // Regression: the back stack sits on HomeKey underneath the
        // login page and first-run onboarding, so the strip leaked
        // below those panels.
        assertFalse(visible(destination = EntryDestination.LOGIN))
        assertFalse(visible(destination = EntryDestination.ONBOARDING))
        // Login and other pushed destinations never get the shell strip.
        assertFalse(visible(current = AccountKey))
        assertFalse(visible(current = LibraryKey))
        assertFalse(visible(current = null))
        // Not while loading or mid profile switch, and never off-demo.
        assertFalse(visible(libraryLoaded = false))
        assertFalse(visible(switchingProfile = true))
        assertFalse(visible(isDemo = false))
    }

    @Test fun entryFullBleedOnlyWhenItIsTheVisibleBranch() {
        // Login is the first page: full-bleed as soon as settings
        // load, before the library/profile bootstrap finishes.
        assertTrue(entryFullBleed(EntryDestination.LOGIN, false, false))
        assertTrue(entryFullBleed(EntryDestination.LOGIN, true, true))
        // Onboarding: loading/error branches win over it in the shell.
        assertTrue(entryFullBleed(EntryDestination.ONBOARDING, true, true))
        assertFalse(entryFullBleed(EntryDestination.ONBOARDING, false, true))
        assertFalse(entryFullBleed(EntryDestination.ONBOARDING, true, false))
        // Normal shell on the dashboard.
        assertFalse(entryFullBleed(EntryDestination.DASHBOARD, true, true))
    }
}
