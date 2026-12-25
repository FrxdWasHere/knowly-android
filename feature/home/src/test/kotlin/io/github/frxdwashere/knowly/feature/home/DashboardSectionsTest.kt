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

    @Test fun todayTileSaysCaughtUpWhenNoWorkWaits() {
        assertEquals(
            HomeTodayPlan.WORK,
            homeTodayPlan(hasWork = true, isDemo = false),
        )
        assertEquals(
            HomeTodayPlan.WORK,
            homeTodayPlan(hasWork = true, isDemo = true),
        )
        assertEquals(
            HomeTodayPlan.CAUGHT_UP,
            homeTodayPlan(hasWork = false, isDemo = false),
        )
        assertEquals(
            HomeTodayPlan.CAUGHT_UP_DEMO,
            homeTodayPlan(hasWork = false, isDemo = true),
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
        // Home card text caps at two lines at normal text (the
        // composables ellipsize the capped text); the cap lifts
        // past 1.3x so 200% font scale wraps in full instead.
        assertEquals(2, homeCardLineCap(fontScale = 1.0f))
        assertEquals(2, homeCardLineCap(fontScale = 1.3f))
        assertEquals(Int.MAX_VALUE, homeCardLineCap(fontScale = 1.31f))
        assertEquals(Int.MAX_VALUE, homeCardLineCap(fontScale = 2.0f))
    }
}
