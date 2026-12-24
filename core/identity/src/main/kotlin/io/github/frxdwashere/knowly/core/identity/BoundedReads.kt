package io.github.frxdwashere.knowly.core.identity

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Hard caps for every identity read. The session and pending-auth
 * files hold a few hundred bytes of tokens/verifier in practice, and
 * the largest legitimate cloud response is a sync snapshot row
 * (inline/plain payload ceiling 10 MiB, chunk pages sized to fit —
 * see SyncLimits.DOWNLOAD_PAGE). Anything past these caps is not
 * ours: a corrupt/planted file or a hostile/broken endpoint must
 * fail closed instead of materialising an unbounded allocation
 * first and being refused afterwards (the same class the notebook
 * bundle/image pickers already cap while reading).
 */
object IdentityLimits {
    /** Encrypted session file ceiling (tokens are ~1 KiB total). */
    const val MAX_SESSION_FILE_BYTES: Int = 64 * 1024

    /** Encrypted pending-auth file ceiling (verifier + state). */
    const val MAX_PENDING_AUTH_FILE_BYTES: Int = 16 * 1024

    /** Single HTTP response body ceiling for gated cloud calls. */
    const val MAX_HTTP_RESPONSE_BYTES: Int = 16 * 1024 * 1024
}

/**
 * Read [input] fully, or null the moment it exceeds [maxBytes] —
 * reading stops at the cap, so an endless stream is refused after
 * at most `maxBytes + buffer` bytes, never allocated whole.
 */
internal fun readStreamCapped(input: InputStream, maxBytes: Int): ByteArray? {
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
 * Read [file] fully, or null if it exceeds [maxBytes]. The length
 * check refuses oversized files without opening them; the capped
 * stream read stays authoritative if the file grows between the
 * check and the read.
 */
internal fun readFileCapped(file: File, maxBytes: Int): ByteArray? {
    if (file.length() > maxBytes) return null
    return file.inputStream().use { readStreamCapped(it, maxBytes) }
}

/**
 * Best-effort zero-overwrite before unlink, bounded: at most
 * [maxWipeBytes] are written, in fixed chunks — never an allocation
 * sized by a corrupt file's length. Bytes past the cap were never
 * ours to wipe; the unlink still happens in the caller.
 */
internal fun wipeFileCapped(file: File, maxWipeBytes: Int) {
    val wipeBytes = minOf(file.length(), maxWipeBytes.toLong())
    if (wipeBytes <= 0) return
    FileOutputStream(file).use { out ->
        val zeros = ByteArray(8 * 1024)
        var remaining = wipeBytes
        while (remaining > 0) {
            val chunk = minOf(remaining, zeros.size.toLong()).toInt()
            out.write(zeros, 0, chunk)
            remaining -= chunk
        }
    }
}
