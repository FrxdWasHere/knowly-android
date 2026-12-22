package io.github.frxdwashere.knowly

import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.core.navigation.AccountKey
import io.github.frxdwashere.knowly.core.navigation.CreateKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.ExamPaperKey
import io.github.frxdwashere.knowly.core.navigation.ExamsKey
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
 * app/src/test. The sidebar exists only on the five tab roots: on
 * Study/DeckDetail a sidebar tap could otherwise destroy a session
 * with no confirmation. Import is a root of its own (Fred's ruling:
 * its own sidebar item, never buried in Library/More), so the sidebar
 * stays visible there with Import selected; leaving Import by sidebar
 * tap is an explicit navigation that discards any staged import
 * preview, exactly like its back affordance.
 */
internal fun isTabRoot(key: NavKey?): Boolean = when (key) {
    HomeKey, ReviewKey, LibraryKey, ImportExportKey, MoreKey -> true
    else -> false
}

internal fun sidebarVisible(key: NavKey?): Boolean = isTabRoot(key)

/** Which sidebar item is highlighted for a pushed destination. */
internal fun selectedTabFor(key: NavKey?): NavKey = when (key) {
    is DeckDetailKey -> LibraryKey
    is StudyKey, is StudySystemsKey -> ReviewKey
    ReviewKey -> ReviewKey
    LibraryKey, is CreateKey, NotebooksKey, is NotebookEditorKey, is PrintKey,
    ExamsKey, is ExamPaperKey -> LibraryKey
    ImportExportKey -> ImportExportKey
    MoreKey, AccountKey, SocialKey -> MoreKey
    else -> HomeKey
}

/** Sidebar form: icon rail, or the expanded labelled sheet. */
internal enum class SidebarMode { RAIL, EXPANDED }

/** At/above this window width the sidebar defaults to expanded. */
internal const val SIDEBAR_EXPANDED_MIN_WIDTH_DP = 840

/** Below this width an expanded sidebar overlays content with a scrim. */
internal const val SIDEBAR_OVERLAY_MAX_WIDTH_DP = 600

/**
 * Adaptive sidebar mode for a window [widthDp] wide. Wide windows get
 * the expanded sheet, phones/medium windows the icon rail; the user's
 * toggle ([userExpanded], null = no choice yet) wins over the width
 * default at any size, so a collapsed wide window and an expanded
 * phone both stay as the user left them across rotation/recreation.
 */
internal fun sidebarMode(widthDp: Int, userExpanded: Boolean?): SidebarMode =
    when (userExpanded) {
        true -> SidebarMode.EXPANDED
        false -> SidebarMode.RAIL
        null -> if (widthDp >= SIDEBAR_EXPANDED_MIN_WIDTH_DP) {
            SidebarMode.EXPANDED
        } else {
            SidebarMode.RAIL
        }
    }

/**
 * An expanded sidebar on a compact window floats over the content
 * (scrim + dismiss on select) instead of crushing it into the
 * remaining strip; at medium width and up it takes layout space.
 */
internal fun sidebarOverlaysContent(widthDp: Int, mode: SidebarMode): Boolean =
    mode == SidebarMode.EXPANDED && widthDp < SIDEBAR_OVERLAY_MAX_WIDTH_DP

/** Tapping the current tab root is a no-op, never a stack reset. */
internal fun tabTapIsNoOp(current: NavKey?, tapped: NavKey): Boolean =
    current == tapped && isTabRoot(current)

/** Guard against duplicate pushes of the same destination. */
internal fun shouldPush(current: NavKey?, next: NavKey): Boolean = current != next

/**
 * Fred's entry ruling: the login page is first. A new account or a
 * local account chosen there goes through onboarding, then the
 * dashboard; an existing account goes straight to the dashboard. The
 * choice persists (DeviceSettings.entryChoice), so later launches
 * open where the choice left off instead of re-asking.
 */
internal enum class EntryChoice(val stored: String) {
    NONE(""),
    NEW_ACCOUNT("new_account"),
    EXISTING_ACCOUNT("existing_account"),
    LOCAL("local"),
    DEMO("demo"),
    SIGNED_OUT("signed_out"),
    ;

    companion object {
        fun fromStored(value: String): EntryChoice =
            entries.firstOrNull { it.stored == value } ?: NONE
    }
}

internal enum class EntryDestination { LOGIN, ONBOARDING, DASHBOARD }

internal fun entryDestination(
    choice: EntryChoice,
    onboardingDone: Boolean,
    editingPlan: Boolean,
): EntryDestination = when {
    // Signed out of an account: back to the login page first, even
    // though onboarding was finished on this device before.
    choice == EntryChoice.SIGNED_OUT && !editingPlan ->
        EntryDestination.LOGIN
    // Plan editing from Settings re-opens onboarding on demand,
    // whatever the entry choice was.
    editingPlan -> EntryDestination.ONBOARDING
    // No choice yet: login first — unless this install already
    // finished onboarding before the ruling shipped, in which case
    // an upgrade must not throw the user back to a login page.
    choice == EntryChoice.NONE ->
        if (onboardingDone) EntryDestination.DASHBOARD else EntryDestination.LOGIN
    // Existing account: already onboarded elsewhere, straight in.
    choice == EntryChoice.EXISTING_ACCOUNT -> EntryDestination.DASHBOARD
    // New account / local / demo: onboarding, then dashboard.
    onboardingDone -> EntryDestination.DASHBOARD
    else -> EntryDestination.ONBOARDING
}

/**
 * The shell demo strip belongs to Home only — and only once Home is
 * actually on screen. The back stack still sits on HomeKey underneath
 * the login page, first-run onboarding / plan editing, the loading
 * and error surfaces, and a profile switch, so keying the strip off
 * the back stack alone leaked it below the onboarding panel. Login
 * (AccountKey) and every other pushed destination carry their own
 * demo affordance, never the shell strip.
 */
internal fun demoBannerVisible(
    isDemo: Boolean,
    current: NavKey?,
    destination: EntryDestination,
    libraryLoaded: Boolean,
    switchingProfile: Boolean,
): Boolean = isDemo && current == HomeKey &&
    destination == EntryDestination.DASHBOARD &&
    libraryLoaded && !switchingProfile

/**
 * Login and onboarding are full-bleed surfaces: when either is the
 * visible branch the shell must not wrap it in the paper pattern,
 * the status-bar/cutout inset padding, the demo strip, or the bottom
 * spacer — the panel color bleeds to every edge and the screen
 * insets its own content. Login shows as soon as settings load (it
 * is the first page; the library keeps loading behind it), while
 * onboarding mirrors the shell branch order: loading/error win over
 * it, so it is only full-bleed once the library is loaded for the
 * ensured profile.
 */
internal fun entryFullBleed(
    destination: EntryDestination,
    libraryLoaded: Boolean,
    profileEnsured: Boolean,
): Boolean = when (destination) {
    EntryDestination.LOGIN -> true
    EntryDestination.ONBOARDING -> libraryLoaded && profileEnsured
    EntryDestination.DASHBOARD -> false
}
