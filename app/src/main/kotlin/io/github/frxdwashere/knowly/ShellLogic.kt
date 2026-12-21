package io.github.frxdwashere.knowly

import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.core.navigation.AccountKey
import io.github.frxdwashere.knowly.core.navigation.CreateKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.NotebookEditorKey
import io.github.frxdwashere.knowly.core.navigation.NotebooksKey
import io.github.frxdwashere.knowly.core.navigation.PrintKey
import io.github.frxdwashere.knowly.core.navigation.SocialKey
import io.github.frxdwashere.knowly.core.navigation.StudySystemsKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey

/**
 * Pure shell navigation decisions (Wave 4 H10/H13, M14), unit-tested in
 * app/src/test. The bottom bar exists only on the four tab roots: on
 * Study/DeckDetail/ImportExport a tab tap could otherwise destroy a
 * session or staged import with no confirmation.
 */
internal fun isTabRoot(key: NavKey?): Boolean = when (key) {
    HomeKey, ReviewKey, LibraryKey, MoreKey -> true
    else -> false
}

internal fun bottomBarVisible(key: NavKey?): Boolean = isTabRoot(key)

/** Which tab is highlighted for a pushed destination. */
internal fun selectedTabFor(key: NavKey?): NavKey = when (key) {
    is DeckDetailKey -> LibraryKey
    is StudyKey, is StudySystemsKey -> ReviewKey
    ReviewKey -> ReviewKey
    LibraryKey, CreateKey, NotebooksKey, is NotebookEditorKey, is PrintKey -> LibraryKey
    MoreKey, ImportExportKey, AccountKey, SocialKey -> MoreKey
    else -> HomeKey
}

/** Tapping the current tab root is a no-op, never a stack reset. */
internal fun tabTapIsNoOp(current: NavKey?, tapped: NavKey): Boolean =
    current == tapped && isTabRoot(current)

/** Guard against duplicate pushes of the same destination. */
internal fun shouldPush(current: NavKey?, next: NavKey): Boolean = current != next

/**
 * The shell demo strip belongs to Home only — and only once Home is
 * actually on screen. The back stack still sits on HomeKey underneath
 * first-run onboarding / plan editing, the loading and error surfaces,
 * and a profile switch, so keying the strip off the back stack alone
 * leaked it below the onboarding panel. Login (AccountKey) and every
 * other pushed destination carry their own demo affordance, never the
 * shell strip.
 */
internal fun demoBannerVisible(
    isDemo: Boolean,
    current: NavKey?,
    onboardingDone: Boolean,
    editingPlan: Boolean,
    libraryLoaded: Boolean,
    switchingProfile: Boolean,
): Boolean = isDemo && current == HomeKey && onboardingDone && !editingPlan &&
    libraryLoaded && !switchingProfile

/**
 * Onboarding is a full-bleed surface: when it is the visible branch the
 * shell must not wrap it in the paper pattern, the status-bar/cutout
 * inset padding, the demo strip, or the bottom spacer — the panel
 * color bleeds to every edge and OnboardingScreen insets its own
 * content. Mirrors the branch order in the shell: loading/error win
 * over onboarding, so it is only active once the library is loaded for
 * the ensured profile.
 */
internal fun onboardingFullBleed(
    libraryLoaded: Boolean,
    profileEnsured: Boolean,
    onboardingDone: Boolean,
    editingPlan: Boolean,
): Boolean = libraryLoaded && profileEnsured && (!onboardingDone || editingPlan)
