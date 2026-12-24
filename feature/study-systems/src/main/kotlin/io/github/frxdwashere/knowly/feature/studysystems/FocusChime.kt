package io.github.frxdwashere.knowly.feature.studysystems

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

/**
 * Focus phase chime, matching web `beep()` in focus.tsx: a 660 Hz
 * sine, gain ramping 0.0001 → 0.18 in 30 ms then decaying
 * exponentially back to 0.0001 by 0.7 s. Pure PCM generation so
 * the envelope is unit-testable; playback lives in the UI layer.
 */
const val FOCUS_CHIME_FREQUENCY_HZ: Double = 660.0
const val FOCUS_CHIME_DURATION_MS: Int = 750

fun focusChimePcm(sampleRateHz: Int = 44_100): ShortArray {
    require(sampleRateHz > 0) { "sample rate must be positive" }
    val frames = sampleRateHz * FOCUS_CHIME_DURATION_MS / 1_000
    val attackFrames = (sampleRateHz * 0.03).toInt().coerceAtLeast(1)
    val decayEndFrames = (sampleRateHz * 0.7).toInt()
    return ShortArray(frames) { frame ->
        val t = frame.toDouble() / sampleRateHz
        val gain = when {
            frame < attackFrames -> {
                // Exponential ramp 0.0001 → 0.18, as web.
                val fraction = frame.toDouble() / attackFrames
                0.0001 * exp(ln(0.18 / 0.0001) * fraction)
            }
            frame < decayEndFrames -> {
                val fraction = (frame - attackFrames).toDouble() /
                    (decayEndFrames - attackFrames).coerceAtLeast(1)
                0.18 * exp(ln(0.0001 / 0.18) * fraction)
            }
            else -> 0.0001
        }
        val sample = sin(2.0 * PI * FOCUS_CHIME_FREQUENCY_HZ * t) * gain
        (sample * Short.MAX_VALUE).toInt()
            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            .toShort()
    }
}

/**
 * Whether a Focus phase change should chime. Web beeps only when
 * the timer itself rolls a phase over — a manual Skip phase /
 * Resume never beeps, and neither does restoring into a phase.
 * The host calls this around its tick only, so [manual] is for
 * callers that share one transition path.
 */
fun shouldChimeFocusPhaseChange(
    wasBreak: Boolean,
    isBreak: Boolean,
    chimeOn: Boolean,
    manual: Boolean = false,
): Boolean = chimeOn && !manual && wasBreak != isBreak
