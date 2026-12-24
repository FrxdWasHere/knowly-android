package io.github.frxdwashere.knowly.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Web `dashboard-sections.test.tsx` in Android terms. */
class DashboardSectionsTest {

    @Test fun dueIsFeaturedFirstInToday() {
        assertEquals(
            listOf(TodayTile.DUE, TodayTile.CONTINUE),
            todayTileOrder(dueCount = 3),
        )
    }

    @Test fun continueLeadsWhenNothingIsDue() {
        assertEquals(
            listOf(TodayTile.CONTINUE, TodayTile.DUE),
            todayTileOrder(dueCount = 0),
        )
    }

    @Test fun sectionsGroupInReadingOrder() {
        assertEquals(
            listOf(
                DashboardSection.TODAY,
                DashboardSection.PROGRESS,
                DashboardSection.TOOLS,
            ),
            dashboardSections(hasDecks = true),
        )
        // No decks: Today has no widgets and is omitted, like web.
        assertEquals(
            listOf(DashboardSection.PROGRESS, DashboardSection.TOOLS),
            dashboardSections(hasDecks = false),
        )
    }
}
