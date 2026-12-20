package io.github.frxdwashere.knowly

import androidx.navigation3.runtime.NavKey
import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MoreKey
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
    is StudyKey -> ReviewKey
    ReviewKey -> ReviewKey
    LibraryKey -> LibraryKey
    MoreKey, ImportExportKey -> MoreKey
    else -> HomeKey
}

/** Tapping the current tab root is a no-op, never a stack reset. */
internal fun tabTapIsNoOp(current: NavKey?, tapped: NavKey): Boolean =
    current == tapped && isTabRoot(current)

/** Guard against duplicate pushes of the same destination. */
internal fun shouldPush(current: NavKey?, next: NavKey): Boolean = current != next
