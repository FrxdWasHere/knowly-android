package io.github.frxdwashere.knowly.feature.home

/**
 * Dashboard section grouping (web `1f31f7c`
 * `dashboard-sections.tsx`, backported in Android terms).
 *
 * Web groups its default (non-custom) dashboard into Today /
 * Progress / Library / Planning / Tools / Community and features
 * the due tile first in Today when anything is due, otherwise
 * Continue studying. Android Home is a single-column phone layout,
 * so the grouping is a reading order over the tiles Home actually
 * has: Today (due hero + continue grid), Progress (summary strip +
 * 7-day activity), Tools (quick actions); the user can reorder or
 * hide those tiles (see HomeLayout.kt). Library/Planning/Community
 * have no Home tile on
 * Android — schedule, SRS forecast and exam readiness live in
 * Review, social is gated — so those sections are omitted rather
 * than faked, exactly as web omits a section with no widgets.
 */
enum class DashboardSection { TODAY, PROGRESS, TOOLS }

/** Tiles inside the Today section, in web order. */
enum class TodayTile { DUE, CONTINUE }

/**
 * Today order: due featured first when anything is due (web
 * `featuredId = dueNow > 0 ? "due" : "continue"`), otherwise
 * Continue studying leads and the due hero follows.
 */
fun todayTileOrder(dueCount: Int): List<TodayTile> =
    if (dueCount > 0) {
        listOf(TodayTile.DUE, TodayTile.CONTINUE)
    } else {
        listOf(TodayTile.CONTINUE, TodayTile.DUE)
    }

/**
 * Line cap for Home card/row text (deck grid, light rows, explore
 * entries): two lines at normal text so rows stay scannable, lifted
 * at large text (>1.3x) so 200% font scale wraps instead of
 * clipping. Capped text must ellipsize (TextOverflow.Ellipsis) —
 * the Compose default clips mid-glyph with no truncation cue; the
 * full text still rides in the merged semantics.
 */
fun homeCardLineCap(fontScale: Float): Int =
    if (fontScale > 1.3f) Int.MAX_VALUE else 2

/** What Home's Today (due) tile says under its due/new/total strip. */
enum class HomeTodayPlan { WORK, CAUGHT_UP, CAUGHT_UP_DEMO }

/**
 * With work waiting the tile shows the plan line (and Start Daily
 * Review). With decks but nothing due or new it must say so —
 * Review's caught-up state — instead of a bare "0 due · 0 new"
 * plan with no button and no explanation. Demo gets its own copy,
 * like Review. (No decks at all never reaches here: the Today
 * tiles are omitted and the empty-library card stands in.)
 */
fun homeTodayPlan(hasWork: Boolean, isDemo: Boolean): HomeTodayPlan =
    when {
        hasWork -> HomeTodayPlan.WORK
        isDemo -> HomeTodayPlan.CAUGHT_UP_DEMO
        else -> HomeTodayPlan.CAUGHT_UP
    }

/** Sections Home renders, in reading order. Today needs decks. */
fun dashboardSections(hasDecks: Boolean): List<DashboardSection> =
    if (hasDecks) {
        listOf(
            DashboardSection.TODAY,
            DashboardSection.PROGRESS,
            DashboardSection.TOOLS,
        )
    } else {
        listOf(DashboardSection.PROGRESS, DashboardSection.TOOLS)
    }
