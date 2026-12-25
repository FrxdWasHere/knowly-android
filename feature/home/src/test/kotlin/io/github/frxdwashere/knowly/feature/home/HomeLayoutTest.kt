package io.github.frxdwashere.knowly.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Home tile layout: default featured order, reorder, hide, repair. */
class HomeLayoutTest {

    @Test fun defaultFeaturesDueFirstWhenAnythingDue() {
        assertEquals(
            listOf(
                HomeTile.DUE, HomeTile.CONTINUE, HomeTile.PROGRESS,
                HomeTile.ACTIVITY, HomeTile.TOOLS, HomeTile.PROFILE,
            ),
            defaultHomeLayout(dueCount = 3).order,
        )
    }

    @Test fun defaultLeadsWithContinueWhenNothingDue() {
        assertEquals(
            listOf(HomeTile.CONTINUE, HomeTile.DUE),
            defaultHomeLayout(dueCount = 0).order.take(2),
        )
    }

    @Test fun moveSwapsOneSlotAndClampsAtEnds() {
        val layout = defaultHomeLayout(dueCount = 1)
        assertEquals(
            listOf(HomeTile.PROFILE, HomeTile.TOOLS),
            layout.moved(HomeTile.PROFILE, -1).order.takeLast(2),
        )
        assertEquals(layout, layout.moved(HomeTile.DUE, -1))
        assertEquals(layout, layout.moved(HomeTile.PROFILE, 1))
    }

    @Test fun hideAndShowRoundTrip() {
        val layout = defaultHomeLayout(dueCount = 1)
            .withVisible(HomeTile.ACTIVITY, false)
        assertEquals(setOf(HomeTile.ACTIVITY), layout.hidden)
        assertEquals(
            layout.order - HomeTile.ACTIVITY,
            layout.visibleTiles(),
        )
        assertEquals(
            emptySet<HomeTile>(),
            layout.withVisible(HomeTile.ACTIVITY, true).hidden,
        )
    }

    @Test fun encodeDecodeRoundTripsOrderAndHidden() {
        val layout = defaultHomeLayout(dueCount = 0)
            .moved(HomeTile.TOOLS, -1)
            .moved(HomeTile.TOOLS, -1)
            .withVisible(HomeTile.PROFILE, false)
            .withVisible(HomeTile.DUE, false)
        assertEquals(layout, decodeHomeLayout(encodeHomeLayout(layout), 9))
    }

    @Test fun savedOrderWinsOverFeaturedSwap() {
        // Saved while nothing was due (Continue first); cards coming
        // due later must not reshuffle the user's layout.
        val saved = encodeHomeLayout(defaultHomeLayout(dueCount = 0))
        assertEquals(
            HomeTile.CONTINUE,
            decodeHomeLayout(saved, dueCount = 5).order.first(),
        )
    }

    @Test fun garbageAndMissingSavesResolveToDefault() {
        val fallback = defaultHomeLayout(dueCount = 2)
        assertEquals(fallback, decodeHomeLayout(null, 2))
        assertEquals(fallback, decodeHomeLayout("", 2))
        assertEquals(fallback, decodeHomeLayout("not a layout", 2))
        assertEquals(fallback, decodeHomeLayout("v9|DUE|", 2))
        assertEquals(fallback, decodeHomeLayout("v1|NOPE,ALSO_NOPE|", 2))
    }

    @Test fun unknownAndDuplicateIdsRepairAndMissingTilesAppend() {
        val repaired = decodeHomeLayout(
            "v1|TOOLS,TOOLS,BOGUS,DUE|BOGUS,ACTIVITY,ACTIVITY",
            dueCount = 1,
        )
        assertEquals(
            listOf(
                HomeTile.TOOLS, HomeTile.DUE, HomeTile.CONTINUE,
                HomeTile.PROGRESS, HomeTile.ACTIVITY, HomeTile.PROFILE,
            ),
            repaired.order,
        )
        assertEquals(setOf(HomeTile.ACTIVITY), repaired.hidden)
    }

    @Test fun sectionHideAndShowActOnEveryTileInSection() {
        val layout = defaultHomeLayout(dueCount = 1)
            .withSectionVisible(DashboardSection.PROGRESS, false)
        assertEquals(
            setOf(HomeTile.PROGRESS, HomeTile.ACTIVITY),
            layout.hidden,
        )
        assertEquals(
            listOf(
                HomeTile.DUE, HomeTile.CONTINUE,
                HomeTile.TOOLS, HomeTile.PROFILE,
            ),
            layout.visibleTiles(),
        )
        assertEquals(
            emptySet<HomeTile>(),
            layout.withSectionVisible(DashboardSection.PROGRESS, true)
                .hidden,
        )
    }

    @Test fun sectionVisibilityDistinguishesPartial() {
        val partial = defaultHomeLayout(dueCount = 1)
            .withVisible(HomeTile.ACTIVITY, false)
        assertEquals(
            false,
            partial.isSectionFullyVisible(DashboardSection.PROGRESS),
        )
        assertEquals(
            true,
            partial.isSectionPartlyVisible(DashboardSection.PROGRESS),
        )
        val hidden = partial
            .withSectionVisible(DashboardSection.PROGRESS, false)
        assertEquals(
            false,
            hidden.isSectionPartlyVisible(DashboardSection.PROGRESS),
        )
        // Showing a partial section reveals the rest, order intact.
        assertEquals(
            defaultHomeLayout(dueCount = 1),
            partial.withSectionVisible(DashboardSection.PROGRESS, true),
        )
    }

    @Test fun moveSectionRegroupsTilesAndClampsAtEnds() {
        val layout = defaultHomeLayout(dueCount = 1)
        assertEquals(
            listOf(
                DashboardSection.TODAY,
                DashboardSection.PROGRESS,
                DashboardSection.TOOLS,
            ),
            layout.sectionsInOrder(),
        )
        assertEquals(
            listOf(
                HomeTile.DUE, HomeTile.CONTINUE, HomeTile.TOOLS,
                HomeTile.PROGRESS, HomeTile.ACTIVITY, HomeTile.PROFILE,
            ),
            layout.movedSection(DashboardSection.TOOLS, -1).order,
        )
        assertEquals(
            layout,
            layout.movedSection(DashboardSection.TODAY, -1),
        )
        assertEquals(
            layout,
            layout.movedSection(DashboardSection.TOOLS, 1),
        )
    }

    @Test fun moveSectionKeepsProfileSlotAndHiddenSet() {
        // Profile dragged to the top, Activity hidden, tiles
        // interleaved: a section move regroups sectioned tiles but
        // Profile stays first and the hidden set is untouched.
        val layout = HomeLayout(
            order = listOf(
                HomeTile.PROFILE, HomeTile.TOOLS, HomeTile.DUE,
                HomeTile.ACTIVITY, HomeTile.CONTINUE,
                HomeTile.PROGRESS,
            ),
            hidden = setOf(HomeTile.ACTIVITY),
        )
        val moved = layout.movedSection(DashboardSection.TOOLS, 1)
        assertEquals(
            listOf(
                HomeTile.PROFILE, HomeTile.DUE, HomeTile.CONTINUE,
                HomeTile.TOOLS, HomeTile.ACTIVITY, HomeTile.PROGRESS,
            ),
            moved.order,
        )
        assertEquals(setOf(HomeTile.ACTIVITY), moved.hidden)
        // Section edits persist through the same v1 encoding.
        assertEquals(moved, decodeHomeLayout(encodeHomeLayout(moved), 0))
    }
}
