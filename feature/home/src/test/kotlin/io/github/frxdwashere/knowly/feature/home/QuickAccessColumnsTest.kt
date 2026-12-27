package io.github.frxdwashere.knowly.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tile-grid column choice: airy two columns on phone, never squeezed. */
class QuickAccessColumnsTest {
    @Test
    fun normalPhone_twoAiryColumns() {
        assertEquals(2, quickAccessColumns(widthDp = 412, fontScale = 1f))
    }

    @Test
    fun narrowPhone_stillTwoColumns() {
        assertEquals(2, quickAccessColumns(widthDp = 320, fontScale = 1f))
    }

    @Test
    fun largeText_twoThenOneWideColumn() {
        assertEquals(2, quickAccessColumns(widthDp = 412, fontScale = 1.3f))
        // 200% gate: one wide tile per row, full title/subtitle.
        assertEquals(1, quickAccessColumns(widthDp = 412, fontScale = 2f))
    }

    @Test
    fun wideWindow_threeColumnsUnlessLargeText() {
        assertEquals(3, quickAccessColumns(widthDp = 840, fontScale = 1f))
        assertEquals(1, quickAccessColumns(widthDp = 840, fontScale = 2f))
    }
}

/**
 * Tile tints must not churn when aapt renumbers resource ids
 * (356ff65 pixel review): the seed is route + icon name, unique
 * per tile and identical across calls/builds.
 */
class QuickAccessTintSeedTest {
    @Test
    fun tintSeed_uniquePerTileAndDeterministic() {
        val tiles = quickAccessGroups(dueBadge = null, demoBadge = null)
            .flatMap { it.tiles }
        val seeds = tiles.map { it.stableTintIndex() }
        assertEquals(tiles.size, seeds.toSet().size)
        assertEquals(seeds, tiles.map { it.stableTintIndex() })
    }
}
