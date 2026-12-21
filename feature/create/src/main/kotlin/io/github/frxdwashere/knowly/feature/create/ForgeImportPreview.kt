package io.github.frxdwashere.knowly.feature.create

import java.util.Locale

/**
 * Content picked from a file (or a very large paste) for Forge import.
 *
 * The full [text] is held here for analysis/import only. It must never
 * be poured into the paste text box: a deck/module JSON is thousands of
 * lines, and an expanding field made the whole screen unusable. The UI
 * shows [name], [sizeBytes], counts, and a truncated preview instead.
 */
data class ForgePickedContent(
    val name: String,
    val sizeBytes: Long,
    val text: String,
) {
    val charCount: Int get() = text.length

    /** Line count without materialising a list of every line. */
    val lineCount: Int
        get() = when {
            text.isEmpty() -> 0
            text.endsWith('\n') -> text.count { it == '\n' }
            else -> text.count { it == '\n' } + 1
        }

    val preview: String get() = truncatedTextPreview(text)

    val previewIsTruncated: Boolean get() = preview.length < text.length
}

/**
 * Pastes longer than this are treated like a picked file (summary +
 * truncated preview) instead of being loaded into the editable box,
 * where laying out megabytes of JSON janks or hangs the screen.
 * Ordinary LLM replies stay editable in the fixed-height box.
 */
const val FORGE_INLINE_REPLY_MAX_CHARS: Int = 20_000

fun forgeContentNeedsSummary(text: String): Boolean =
    text.length > FORGE_INLINE_REPLY_MAX_CHARS

/** "512 B", "12.4 KB", "3 MB" — one decimal, trailing ".0" dropped. */
fun formatByteSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = "B"
    for (next in units) {
        if (value < 1024) break
        value /= 1024
        unit = next
    }
    val formatted = String.format(Locale.US, "%.1f", value)
        .removeSuffix(".0")
    return "$formatted $unit"
}

/**
 * Head of [text] bounded by both characters and lines, with an
 * ellipsis line when anything was cut. Bounds the composed text no
 * matter how large the import is, including single-line minified JSON.
 */
fun truncatedTextPreview(
    text: String,
    maxChars: Int = 600,
    maxLines: Int = 8,
): String {
    require(maxChars > 0 && maxLines > 0)
    if (text.length <= maxChars && text.count { it == '\n' } < maxLines) {
        return text
    }
    var end = minOf(text.length, maxChars)
    var lines = 1
    var i = 0
    while (i < end) {
        if (text[i] == '\n') {
            lines++
            if (lines > maxLines) {
                end = i
                break
            }
        }
        i++
    }
    return text.substring(0, end).trimEnd() + "\n…"
}
