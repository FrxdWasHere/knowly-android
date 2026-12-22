package io.github.frxdwashere.knowly.feature.reader

import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderImageTest {

    @Test fun sampleSizeKeepsImagesInsideBudgetUntouched() {
        assertEquals(1, imageSampleSize(800, 600))
        assertEquals(1, imageSampleSize(MAX_IMAGE_EDGE_PX, 900))
        assertEquals(1, imageSampleSize(900, MAX_IMAGE_EDGE_PX))
    }

    @Test fun sampleSizeBringsLongestEdgeInsideBudget() {
        // 4000x3000 camera image: /4 = 1000x750 (~3 MB, not ~48 MB).
        assertEquals(4, imageSampleSize(4000, 3000))
        // Portrait keys off height, not width.
        assertEquals(4, imageSampleSize(3000, 4000))
        // Exactly double the budget halves to the budget.
        assertEquals(2, imageSampleSize(MAX_IMAGE_EDGE_PX * 2, 100))
        // One pixel over the budget still samples (power of two).
        assertEquals(2, imageSampleSize(MAX_IMAGE_EDGE_PX + 1, 100))
        for ((width, height) in listOf(8000 to 8000, 6000 to 400, 400 to 6000)) {
            val sample = imageSampleSize(width, height)
            assertTrue(
                "$width x $height sampled by $sample",
                maxOf(width, height) / sample <= MAX_IMAGE_EDGE_PX,
            )
        }
    }

    @Test fun sampleSizeToleratesUndecodableBounds() {
        assertEquals(1, imageSampleSize(0, 0))
        assertEquals(1, imageSampleSize(-1, 500))
        assertEquals(1, imageSampleSize(500, 500, maxEdge = 0))
    }

    @Test fun cacheKeyKeepsShortSourcesVerbatim() {
        assertEquals("https://example.com/a.png", imageCacheKey("https://example.com/a.png"))
        assertEquals("", imageCacheKey(""))
    }

    @Test fun cacheKeyDoesNotRetainLongDataUris() {
        val dataUri = "data:image/png;base64," + "A".repeat(100_000)
        val key = imageCacheKey(dataUri)
        assertTrue(key.length < 64)
        assertEquals(key, imageCacheKey(dataUri))
    }

    @Test fun readCappedReturnsBytesAtOrUnderCap() {
        assertArrayEquals(
            byteArrayOf(1, 2, 3),
            readCapped(ByteArrayInputStream(byteArrayOf(1, 2, 3)), maxBytes = 3),
        )
        assertArrayEquals(
            ByteArray(0),
            readCapped(ByteArrayInputStream(ByteArray(0)), maxBytes = 3),
        )
        val large = ByteArray(100_000) { (it % 251).toByte() }
        assertArrayEquals(
            large,
            readCapped(ByteArrayInputStream(large), maxBytes = large.size),
        )
    }

    @Test fun readCappedRejectsOverCapWithoutMaterialising() {
        assertNull(
            readCapped(ByteArrayInputStream(ByteArray(4)), maxBytes = 3),
        )
        assertNull(
            readCapped(ByteArrayInputStream(ByteArray(1_000_000)), maxBytes = 999_999),
        )
    }

    private fun cache(maxBytes: Long) =
        ByteLruCache<String, String>(maxBytes) { it.length.toLong() }

    @Test fun lruEvictsLeastRecentlyUsedOverBudget() {
        val cache = cache(maxBytes = 10)
        cache.put("a", "12345")
        cache.put("b", "12345")
        // Touching "a" makes "b" the eldest; the next put evicts "b".
        assertEquals("12345", cache.get("a"))
        cache.put("c", "12345")
        assertEquals("12345", cache.get("a"))
        assertNull(cache.get("b"))
        assertEquals("12345", cache.get("c"))
        assertEquals(10L, cache.retainedBytes())
        assertEquals(2, cache.size())
    }

    @Test fun lruNeverStoresEntryOverWholeBudget() {
        val cache = cache(maxBytes = 4)
        cache.put("big", "12345")
        assertNull(cache.get("big"))
        assertEquals(0L, cache.retainedBytes())
    }

    @Test fun lruReplacementReaccountsBytes() {
        val cache = cache(maxBytes = 10)
        cache.put("a", "12345678")
        cache.put("a", "12")
        assertEquals(2L, cache.retainedBytes())
        assertEquals(1, cache.size())
        cache.put("b", "12345678")
        assertEquals(10L, cache.retainedBytes())
        assertEquals("12", cache.get("a"))
    }

    @Test fun failureCacheExpiresAfterTtlAndClearsOnSuccess() {
        val cache = ImageFailureCache(ttlMs = 60_000)
        assertFalse(cache.isFailed("a", nowMs = 0))
        cache.record("a", nowMs = 1_000)
        assertTrue(cache.isFailed("a", nowMs = 1_000))
        assertTrue(cache.isFailed("a", nowMs = 60_999))
        // At the TTL the next composition may retry once.
        assertFalse(cache.isFailed("a", nowMs = 61_000))
        cache.record("a", nowMs = 100_000)
        cache.clear("a")
        assertFalse(cache.isFailed("a", nowMs = 100_001))
    }

    @Test fun failureCacheEvictsEldestOverBound() {
        val cache = ImageFailureCache(ttlMs = 60_000, maxEntries = 2)
        cache.record("a", nowMs = 0)
        cache.record("b", nowMs = 1)
        cache.record("c", nowMs = 2)
        assertFalse(cache.isFailed("a", nowMs = 3))
        assertTrue(cache.isFailed("b", nowMs = 3))
        assertTrue(cache.isFailed("c", nowMs = 3))
    }

    @Test fun singleFlightSharesOneLoadPerKey() = runBlocking {
        val loader = SingleFlightLoader<String, Int>(
            CoroutineScope(Dispatchers.Default),
        )
        val calls = AtomicInteger(0)
        val load: suspend () -> Int = {
            calls.incrementAndGet()
            delay(50)
            7
        }
        val first = async { loader.load("img", load) }
        val second = async { loader.load("img", load) }
        assertEquals(7, first.await())
        assertEquals(7, second.await())
        assertEquals(1, calls.get())
        // Completed loads are forgotten: a later load runs again
        // (the bitmap/failure caches decide if it is needed).
        assertEquals(7, loader.load("img", load))
        assertEquals(2, calls.get())
        // Different keys load independently.
        assertEquals(7, loader.load("other", load))
        assertEquals(3, calls.get())
    }
}
