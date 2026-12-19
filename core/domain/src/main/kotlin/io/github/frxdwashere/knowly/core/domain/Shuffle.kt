package io.github.frxdwashere.knowly.core.domain

/**
 * Seeded presentation shuffle (mulberry32). Answers shuffle everywhere
 * presentation requires it; authored order in storage is never overwritten.
 * Deterministic per seed so sessions are reproducible and testable against
 * the golden vectors in fixtures/.
 */
class Mulberry32(seed: Int) {
    private var state: Int = seed

    /** Next value in [0, 1). */
    fun nextDouble(): Double {
        state += 0x6D2B79F5.toInt()
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + ((t xor (t ushr 7)) * (t or 61)))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }
}

/** Fisher-Yates shuffle driven by [random]; returns a new list. */
fun <T> List<T>.seededShuffled(random: Mulberry32): List<T> {
    val result = toMutableList()
    for (i in result.lastIndex downTo 1) {
        val j = (random.nextDouble() * (i + 1)).toInt().coerceIn(0, i)
        val tmp = result[i]; result[i] = result[j]; result[j] = tmp
    }
    return result
}

/** Fisher-Yates shuffle driven by a fresh [Mulberry32] with [seed]. */
fun <T> List<T>.seededShuffled(seed: Int): List<T> = seededShuffled(Mulberry32(seed))
