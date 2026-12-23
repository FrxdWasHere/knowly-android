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
        // Import is its own bottom-bar root, never buried in
        // Library/More.
        assertTrue(bottomBarVisible(ImportExportKey))
        assertTrue(bottomBarVisible(MoreKey))
        // A bottom-bar tap here could destroy a session (M14).
        assertFalse(bottomBarVisible(StudyKey("deck", "study")))
        assertFalse(bottomBarVisible(DeckDetailKey("deck")))
        assertFalse(bottomBarVisible(null))
    }

    @Test fun selectedTabFollowsPushedDestination() {
        assertEquals(LibraryKey, selectedTabFor(DeckDetailKey("deck")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("mixed", "review")))
        // Import highlights itself, not More.
        assertEquals(ImportExportKey, selectedTabFor(ImportExportKey))
        assertEquals(HomeKey, selectedTabFor(HomeKey))
        assertEquals(HomeKey, selectedTabFor(null))
    }

    @Test fun bottomBarHiddenOnPushedDestinations() {
        // Pushed destinations keep their owning tab for the
        // highlight, but the bar itself never shows on them.
        for (pushed in listOf<NavKey>(
            StudyKey("deck", "study"),
            StudyKey("mixed", "review"),
            DeckDetailKey("deck"),
            AccountKey,
        )) {
            assertFalse("no bottom bar on $pushed", bottomBarVisible(pushed))
            assertTrue(
                "owning tab of $pushed is a root",
                isTabRoot(selectedTabFor(pushed)),
            )
        }
        assertFalse(bottomBarVisible(null))
    }

    @Test fun bottomBarGateAlsoNeedsDashboardEntry() {
        // The shell shows the bar only when bottomBarVisible(current)
        // AND the entry destination is the dashboard: login and
        // onboarding own the window even though the back stack sits
        // on HomeKey underneath them.
        assertTrue(bottomBarVisible(HomeKey))
        assertEquals(
            EntryDestination.LOGIN,
            entryDestination(
                EntryChoice.NONE,
                onboardingDone = false,
                editingPlan = false,
            ),
        )
        assertEquals(
            EntryDestination.ONBOARDING,
            entryDestination(
                EntryChoice.LOCAL,
                onboardingDone = false,
                editingPlan = false,
            ),
        )
        assertEquals(
            EntryDestination.DASHBOARD,
            entryDestination(
                EntryChoice.LOCAL,
                onboardingDone = true,
                editingPlan = false,
            ),
        )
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
        // Never over the password-entry screen.
        assertFalse(
            demoBannerVisible(
                isDemo = true,
                current = HomeKey,
                destination = EntryDestination.DASHBOARD,
                libraryLoaded = true,
                switchingProfile = false,
                passwordResetPending = true,
            ),
        )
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
        // Password entry after a reset link owns the window ahead
        // of whatever destination sits underneath it.
        for (destination in EntryDestination.entries) {
            assertTrue(
                entryFullBleed(
                    destination,
                    libraryLoaded = false,
                    profileEnsured = false,
                    passwordResetPending = true,
                ),
            )
        }
    }

    @Test fun startupRestoreOnlyForAccountOrNoChoiceOrReset() {
        // Account entries and no-choice installs re-prove the
        // stored session at startup.
        for (choice in listOf(
            EntryChoice.NONE,
            EntryChoice.EXISTING_ACCOUNT,
            EntryChoice.NEW_ACCOUNT,
        )) {
            assertTrue(
                "$choice restores",
                startupRestoreWanted(choice, passwordResetPending = false),
            )
        }
        // Local/demo/signed-out choices never resurrect account
        // state the user walked away from.
        for (choice in listOf(
            EntryChoice.LOCAL, EntryChoice.DEMO, EntryChoice.SIGNED_OUT,
        )) {
            assertFalse(
                "$choice does not restore",
                startupRestoreWanted(choice, passwordResetPending = false),
            )
        }
        // A pending password reset always restores: its session
        // came from the reset link, whatever choice was stored.
        for (choice in EntryChoice.entries) {
            assertTrue(
                "$choice with reset pending restores",
                startupRestoreWanted(choice, passwordResetPending = true),
            )
        }
    }

    @Test fun startupAuthRouteKeepsLoginFirst() {
        fun route(
            choice: EntryChoice,
            onboardingDone: Boolean = true,
            signedIn: Boolean = false,
            reauthRequired: Boolean = false,
            passwordResetPending: Boolean = false,
        ) = startupAuthRoute(
            choice, onboardingDone, signedIn, reauthRequired,
            passwordResetPending,
        )

        // Proved session, no choice, onboarding not done: existing
        // account straight to dashboard (pre-existing behaviour).
        assertEquals(
            StartupAuthRoute.EXISTING_TO_DASHBOARD,
            route(
                EntryChoice.NONE,
                onboardingDone = false,
                signedIn = true,
            ),
        )
        // Upgrade-path local user (onboarded, no choice): a stray
        // session never reroutes them, live or dead.
        assertEquals(
            StartupAuthRoute.STAY,
            route(EntryChoice.NONE, signedIn = true),
        )
        assertEquals(
            StartupAuthRoute.STAY,
            route(EntryChoice.NONE, reauthRequired = true),
        )
        // Returning account user, session live (incl. offline
        // refresh failure, which keeps SignedIn): stay put.
        assertEquals(
            StartupAuthRoute.STAY,
            route(EntryChoice.EXISTING_ACCOUNT, signedIn = true),
        )
        assertEquals(
            StartupAuthRoute.STAY,
            route(
                EntryChoice.NEW_ACCOUNT,
                onboardingDone = false,
                signedIn = true,
            ),
        )
        // Session proved revoked/corrupt: account entries go back
        // to login first, like a sign-out.
        assertEquals(
            StartupAuthRoute.SIGNED_OUT_TO_LOGIN,
            route(EntryChoice.EXISTING_ACCOUNT, reauthRequired = true),
        )
        assertEquals(
            StartupAuthRoute.SIGNED_OUT_TO_LOGIN,
            route(
                EntryChoice.NEW_ACCOUNT,
                onboardingDone = false,
                reauthRequired = true,
            ),
        )
        // No session at all changes nothing (login-first already
        // governs the no-choice/signed-out destinations).
        assertEquals(StartupAuthRoute.STAY, route(EntryChoice.NONE))
        assertEquals(
            StartupAuthRoute.STAY,
            route(EntryChoice.EXISTING_ACCOUNT),
        )
        // The password-entry screen owns routing while a reset is
        // pending, whatever startup proof found.
        assertEquals(
            StartupAuthRoute.STAY,
            route(
                EntryChoice.SIGNED_OUT,
                signedIn = true,
                passwordResetPending = true,
            ),
        )
        assertEquals(
            StartupAuthRoute.STAY,
            route(
                EntryChoice.EXISTING_ACCOUNT,
                reauthRequired = true,
                passwordResetPending = true,
            ),
        )
    }
}
