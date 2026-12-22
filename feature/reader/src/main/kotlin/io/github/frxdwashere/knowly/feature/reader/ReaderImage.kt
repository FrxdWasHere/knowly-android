package io.github.frxdwashere.knowly.feature.reader

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Reader image-block memory budget. A lesson image renders at most
 * the content column wide (well under 1,600 px on a phone beside the
 * sidebar rail), so decoding a camera-sized original only buys jank:
 * a 4000x3000 bitmap is ~48 MB and re-decoding it on every scroll-back
 * (LazyColumn disposes the block) stalls the frame and, for remote
 * images, re-downloads it. The helpers here are pure so the budget
 * maths is unit-tested without Android stubs; BlockRenderer owns the
 * BitmapFactory/cache wiring.
 */

/** Compressed-size cap for any image source, as before. */
internal const val MAX_IMAGE_BYTES = 8 * 1024 * 1024

/** Longest decoded edge; see the file doc for the display-width maths. */
internal const val MAX_IMAGE_EDGE_PX = 1_600

/**
 * Power-of-two `inSampleSize` bringing the longest edge to at most
 * [maxEdge]. Sampling only ever shrinks: images already inside the
 * budget (and undecodable bounds) sample by 1.
 */
internal fun imageSampleSize(
    width: Int,
    height: Int,
    maxEdge: Int = MAX_IMAGE_EDGE_PX,
): Int {
    if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
    val longest = maxOf(width, height)
    var sample = 1
    while (longest / sample > maxEdge) {
        sample *= 2
    }
    return sample
}

/**
 * Cache key for an image source. Short sources key verbatim; a data
 * URI can be megabytes of base64 and must not be retained as a key,
 * so long sources key by length + hash (the block that produced the
 * source is the only writer, and a collision would need the same
 * length and 32-bit hash across one lesson's images).
 */
internal fun imageCacheKey(url: String): String =
    if (url.length <= 1_024) {
        url
    } else {
        "long:${url.length}:${url.hashCode()}"
    }

/**
 * Read [input] fully, or null the moment it exceeds [maxBytes] —
 * never materialising an unbounded stream (the content/file path
 * used to `readBytes()` first and check the size afterwards).
 */
internal fun readCapped(input: InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return null
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/**
 * Byte-budget LRU: evicts least-recently-used entries until the
 * retained [sizeOf] total fits [maxBytes]. An entry larger than the
 * whole budget is never stored. Thread-safe; image loads finish on
 * IO while composition reads.
 */
internal class ByteLruCache<K, V>(
    private val maxBytes: Long,
    private val sizeOf: (V) -> Long,
) {
    private val entries = LinkedHashMap<K, V>(16, 0.75f, true)
    private var retainedBytes = 0L

    @Synchronized
    fun get(key: K): V? = entries[key]

    @Synchronized
    fun put(key: K, value: V) {
        val size = sizeOf(value).coerceAtLeast(0L)
        entries.remove(key)?.let { retainedBytes -= sizeOf(it).coerceAtLeast(0L) }
        if (size > maxBytes) return
        entries[key] = value
        retainedBytes += size
        val iterator = entries.entries.iterator()
        while (retainedBytes > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            // The just-put entry is most-recently-used, so it is
            // evicted last; size <= maxBytes guarantees termination
            // before reaching it unless it is the only entry left.
            retainedBytes -= sizeOf(eldest.value).coerceAtLeast(0L)
            iterator.remove()
        }
    }

    @Synchronized
    fun retainedBytes(): Long = retainedBytes

    @Synchronized
    fun size(): Int = entries.size
}

/**
 * Negative cache for failed image loads, with a TTL. Without it a
 * broken/unreachable URL re-downloaded (and re-flashed the skeleton)
 * on every scroll-back into composition, forever. Within [ttlMs] a
 * failed source renders its fallback immediately; after the TTL the
 * next composition retries once. Bounded to [maxEntries] keys,
 * eldest evicted. Thread-safe; loads finish on IO.
 */
internal class ImageFailureCache(
    private val ttlMs: Long,
    private val maxEntries: Int = 128,
) {
    private val failedAtMs = LinkedHashMap<String, Long>()

    @Synchronized
    fun isFailed(key: String, nowMs: Long): Boolean {
        val failedAt = failedAtMs[key] ?: return false
        if (nowMs - failedAt >= ttlMs) {
            failedAtMs.remove(key)
            return false
        }
        return true
    }

    @Synchronized
    fun record(key: String, nowMs: Long) {
        failedAtMs.remove(key)
        failedAtMs[key] = nowMs
        while (failedAtMs.size > maxEntries) {
            failedAtMs.remove(failedAtMs.keys.first())
        }
    }

    @Synchronized
    fun clear(key: String) {
        failedAtMs.remove(key)
    }
}

/**
 * Single-flight loader: concurrent loads of the same key share one
 * [Deferred] instead of each downloading/decoding the same image
 * (the same source in two blocks, or scroll-back while the first
 * load is still running). Loads run in [scope], not the caller's,
 * so a block scrolling out of composition does not cancel a load
 * other blocks are awaiting — it finishes into the bitmap cache.
 * Completed loads are forgotten; the caller's own cache decides
 * whether a later load is needed at all.
 */
internal class SingleFlightLoader<K, V>(
    private val scope: CoroutineScope,
) {
    private val inFlight = HashMap<K, Deferred<V>>()

    suspend fun load(key: K, loader: suspend () -> V): V {
        val deferred = synchronized(inFlight) {
            inFlight.getOrPut(key) {
                scope.async {
                    try {
                        loader()
                    } finally {
                        synchronized(inFlight) { inFlight.remove(key) }
                    }
                }
            }
        }
        return deferred.await()
    }
}
