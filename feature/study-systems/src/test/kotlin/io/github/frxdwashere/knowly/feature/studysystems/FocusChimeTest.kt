package io.github.frxdwashere.knowly.feature.studysystems

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusChimeTest {

    @Test fun pcmMatchesWebEnvelope() {
        val pcm = focusChimePcm(44_100)
        // 0.75 s at 44.1 kHz.
        assertEquals(33_075, pcm.size)
        // Starts near silence (gain 0.0001), peaks near the web
        // 0.18 gain, and is back near silence by 0.7 s.
        assertTrue(abs(pcm[0].toInt()) < 100)
        val peak = pcm.maxOf { abs(it.toInt()) }
        assertTrue(peak in 4_000..7_000)
        val tail = pcm.sliceArray(30_870 until pcm.size)
        assertTrue(tail.maxOf { abs(it.toInt()) } < 100)
        // 660 Hz: roughly 495 zero crossings over 0.75 s.
        var crossings = 0
        for (i in 1 until pcm.size) {
            if ((pcm[i - 1] < 0) != (pcm[i] < 0)) crossings++
        }
        assertTrue(crossings in 900..1_100)
    }

    @Test fun pcmScalesWithSampleRate() {
        // 0.75 s of frames at whatever rate playback requests,
        // peak still bounded by the web 0.18 gain.
        for (rate in listOf(22_050, 44_100, 48_000)) {
            val pcm = focusChimePcm(rate)
            assertEquals(rate * FOCUS_CHIME_DURATION_MS / 1_000, pcm.size)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue(peak in 4_000..7_000)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun pcmRejectsNonPositiveSampleRate() {
        focusChimePcm(0)
    }

    @Test fun chimeOnlyOnNaturalRollover() {
        assertTrue(
            shouldChimeFocusPhaseChange(
                wasBreak = false, isBreak = true, chimeOn = true,
            ),
        )
        assertTrue(
            shouldChimeFocusPhaseChange(
                wasBreak = true, isBreak = false, chimeOn = true,
            ),
        )
        assertFalse(
            shouldChimeFocusPhaseChange(
                wasBreak = false, isBreak = false, chimeOn = true,
            ),
        )
        assertFalse(
            shouldChimeFocusPhaseChange(
                wasBreak = false, isBreak = true, chimeOn = false,
            ),
        )
        assertFalse(
            shouldChimeFocusPhaseChange(
                wasBreak = false, isBreak = true, chimeOn = true,
                manual = true,
            ),
        )
    }
}
