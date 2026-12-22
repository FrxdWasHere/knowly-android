package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.media.MAX_DECODED_MEDIA_DIMENSION
import io.github.frxdwashere.knowly.feature.notebooks.media.mediaDecodeSampleSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookMediaTest {

    @Test
    fun mediaInsideBudgetDecodesUnsampled() {
        // App-produced media: stored images cap at 1600, an A4 PDF
        // background renders near 893x1263. Neither may be sampled.
        assertEquals(1, mediaDecodeSampleSize(1600, 1200))
        assertEquals(1, mediaDecodeSampleSize(893, 1263))
        assertEquals(1, mediaDecodeSampleSize(MAX_DECODED_MEDIA_DIMENSION, 100))
    }

    @Test
    fun oversizedMediaSamplesDownToBudget() {
        assertEquals(2, mediaDecodeSampleSize(4000, 3000))
        assertEquals(4, mediaDecodeSampleSize(8000, 1000))
        assertEquals(2, mediaDecodeSampleSize(MAX_DECODED_MEDIA_DIMENSION + 1, 10))
        for ((width, height) in listOf(4000 to 3000, 8000 to 1000, 12000 to 9000)) {
            val sample = mediaDecodeSampleSize(width, height)
            assertTrue(maxOf(width, height) / sample <= MAX_DECODED_MEDIA_DIMENSION)
        }
    }

    @Test
    fun undecodableBoundsSampleByOne() {
        assertEquals(1, mediaDecodeSampleSize(0, 0))
        assertEquals(1, mediaDecodeSampleSize(-1, 4000))
        assertEquals(1, mediaDecodeSampleSize(4000, 3000, maxDimension = 0))
    }
}
