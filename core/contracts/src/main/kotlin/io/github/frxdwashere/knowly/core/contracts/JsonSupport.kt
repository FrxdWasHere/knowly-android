package io.github.frxdwashere.knowly.core.contracts

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** Shared total-parsing helpers. Nothing here throws on damaged input. */
internal object JsonSupport {
    val json = Json { ignoreUnknownKeys = true }

    /** Parse or null; also swallows stack overflow from hostile nesting. */
    fun parseOrNull(text: String): JsonElement? = try {
        json.parseToJsonElement(text.removePrefix("\uFEFF").trim())
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    }

    /**
     * UTF-8 byte length of [text] without materialising a byte copy.
     * Stops as soon as the count exceeds [limit] (returns a value > limit),
     * so a hostile multi-byte string fails the size cap in one linear pass
     * instead of being measured as UTF-16 units.
     */
    fun utf8LengthUpTo(text: String, limit: Long): Long {
        var bytes = 0L
        var i = 0
        while (i < text.length) {
            val c = text[i]
            bytes += when {
                c.code < 0x80 -> 1
                c.code < 0x800 -> 2
                c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> {
                    i++
                    4
                }
                else -> 3
            }
            if (bytes > limit) return bytes
            i++
        }
        return bytes
    }

    /** Result of the bounded pre-validation tree scan. */
    class TreeScan(val depthExceeded: Boolean, val nodeBudgetExceeded: Boolean)

    /**
     * Iterative depth + node-count scan with early exit: hostile nesting or
     * a node flood is refused after O(budget) work, never by walking (or
     * building path strings for) the whole tree first.
     */
    fun scanTree(root: JsonElement, maxDepth: Int, maxNodes: Int): TreeScan {
        var nodes = 0
        val stack = ArrayDeque<Pair<JsonElement, Int>>()
        stack.addLast(root to 1)
        while (stack.isNotEmpty()) {
            val (el, d) = stack.removeLast()
            if (d > maxDepth) return TreeScan(depthExceeded = true, nodeBudgetExceeded = false)
            if (++nodes > maxNodes) return TreeScan(depthExceeded = false, nodeBudgetExceeded = true)
            when (el) {
                is JsonObject -> el.values.forEach { stack.addLast(it to d + 1) }
                is JsonArray -> el.forEach { stack.addLast(it to d + 1) }
                else -> Unit
            }
        }
        return TreeScan(depthExceeded = false, nodeBudgetExceeded = false)
    }

    /** Path segment with hostile key lengths truncated (paths stay bounded). */
    fun child(path: String, key: String): String =
        if (key.length <= 64) "$path.$key" else "$path.${key.take(61)}…"

    fun index(path: String, i: Int): String = "$path[$i]"

    /**
     * Recursive null hunt: every JSON null anywhere. Callers run
     * [scanTree] first, so the tree (and therefore this walk and its path
     * strings) is already node-bounded; reporting is capped with a summary.
     */
    fun huntNulls(root: JsonElement, errors: ErrorBag, cap: Int = 50) {
        var found = 0
        val stack = ArrayDeque<Pair<JsonElement, String>>()
        stack.addLast(root to "$")
        while (stack.isNotEmpty()) {
            val (el, path) = stack.removeLast()
            when (el) {
                is JsonNull -> {
                    found++
                    if (found <= cap) {
                        errors.err(
                            ContractCodes.NULL_VALUE, path,
                            "JSON null is not allowed in structured import; " +
                                "delete the key instead of nulling it.",
                        )
                    }
                }
                is JsonObject -> el.entries.reversed().forEach {
                    stack.addLast(it.value to child(path, it.key))
                }
                is JsonArray -> el.indices.reversed().forEach {
                    stack.addLast(el[it] to index(path, it))
                }
                else -> Unit
            }
        }
        if (found > cap) {
            errors.err(
                ContractCodes.NULL_VALUE, "$",
                "$found JSON nulls found; only the first $cap paths are listed.",
            )
        }
    }

    /**
     * Duplicate object keys in the raw [text], as (path, key) pairs, capped
     * at [cap]. kotlinx collapses duplicates last-wins, which would let a
     * second `"whyCorrect": "…"` hide a first `"whyCorrect": null` from the
     * null hunt — strict import rejects duplicates outright. Linear scan,
     * string/escape aware; malformed JSON yields whatever was found before
     * the damage (the real parser reports the syntax error separately).
     */
    fun duplicateKeys(text: String, cap: Int = 50): List<Pair<String, String>> {
        val found = mutableListOf<Pair<String, String>>()
        val scanner = DuplicateKeyScanner(text, cap, found)
        try {
            scanner.scan()
        } catch (e: Exception) {
            // Total function: a scanner hiccup must never break import.
        }
        return found
    }

    /** Non-overlapping "___" count, left to right (web BLANK_TOKEN rule). */
    fun placeholderCount(text: String): Int {
        var count = 0
        var i = 0
        while (true) {
            val at = text.indexOf("___", i)
            if (at < 0) return count
            count++
            i = at + 3
        }
    }

    fun normalizeKey(s: String): String = s.trim().lowercase()

    fun isSafeMediaUrl(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("https://") || u.startsWith("data:image/")
    }

    /**
     * Which of [patterns] occur in [text], in one Aho-Corasick pass:
     * O(|text| + total pattern length), never O(|text| × patterns) like a
     * `contains` per highlight over a 200k markdown body. Exact,
     * case-sensitive matching. Empty patterns never match.
     */
    fun patternsPresent(text: String, patterns: List<String>): BooleanArray {
        val present = BooleanArray(patterns.size)
        // Trie nodes: transitions, failure link, pattern indices ending here
        // (including via failure suffixes, merged during BFS).
        val next = mutableListOf(mutableMapOf<Char, Int>())
        val fail = mutableListOf(0)
        val out = mutableListOf(mutableListOf<Int>())
        patterns.forEachIndexed { index, pattern ->
            if (pattern.isEmpty()) return@forEachIndexed
            var node = 0
            for (c in pattern) {
                val target = next[node][c]
                if (target == null) {
                    next[node][c] = next.size
                    next += mutableMapOf<Char, Int>()
                    fail += 0
                    out += mutableListOf<Int>()
                    node = next.lastIndex
                } else {
                    node = target
                }
            }
            out[node] += index
        }
        // Breadth-first failure links.
        val queue = ArrayDeque<Int>()
        for ((_, childNode) in next[0]) {
            fail[childNode] = 0
            queue.addLast(childNode)
        }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            out[node].addAll(out[fail[node]])
            for ((c, childNode) in next[node]) {
                var f = fail[node]
                while (f != 0 && c !in next[f]) f = fail[f]
                fail[childNode] = next[f][c] ?: 0
                queue.addLast(childNode)
            }
        }
        var node = 0
        var remaining = patterns.count { it.isNotEmpty() }
        for (c in text) {
            while (node != 0 && c !in next[node]) node = fail[node]
            node = next[node][c] ?: 0
            for (index in out[node]) {
                if (!present[index]) {
                    present[index] = true
                    if (--remaining == 0) return present
                }
            }
        }
        return present
    }
}

/**
 * Iterative JSON token scanner tracking object key sets per nesting level.
 * Only structure is tracked; values are skipped token by token. Depth is
 * bounded by the caller's size cap and an explicit frame cap.
 */
private class DuplicateKeyScanner(
    private val text: String,
    private val cap: Int,
    private val found: MutableList<Pair<String, String>>,
) {
    private var pos = 0

    private class Frame(
        val isObject: Boolean,
        val path: String,
        val keys: MutableSet<String> = mutableSetOf(),
        var expectingKey: Boolean = true,
        var currentKey: String? = null,
        var index: Int = 0,
    )

    fun scan() {
        val stack = ArrayDeque<Frame>()
        var rootPath = "$"
        while (true) {
            skipWhitespace()
            if (pos >= text.length || found.size >= cap) return
            val frame = stack.lastOrNull()
            when (val c = text[pos]) {
                '{', '[' -> {
                    val path = valuePath(frame, rootPath)
                    pos++
                    if (stack.size >= MAX_SCAN_DEPTH) return
                    stack.addLast(Frame(isObject = c == '{', path = path))
                    afterValue(frame)
                }
                '}', ']' -> {
                    pos++
                    if (stack.isEmpty()) return
                    stack.removeLast()
                }
                ',' -> pos++
                ':' -> pos++
                '"' -> {
                    val value = readString() ?: return
                    if (frame != null && frame.isObject && frame.expectingKey) {
                        if (!frame.keys.add(value)) {
                            found += frame.path to value
                            if (found.size >= cap) return
                        }
                        frame.currentKey = value
                        frame.expectingKey = false
                    } else {
                        afterValue(frame)
                    }
                }
                else -> {
                    // Number / true / false / null literal: skip to delimiter.
                    if (!skipLiteral()) return
                    afterValue(frame)
                }
            }
            if (stack.isEmpty() && pos >= text.length) return
            rootPath = "$"
        }
    }

    private fun valuePath(frame: Frame?, rootPath: String): String = when {
        frame == null -> rootPath
        frame.isObject -> JsonSupport.child(frame.path, frame.currentKey ?: "?")
        else -> JsonSupport.index(frame.path, frame.index)
    }

    private fun afterValue(frame: Frame?) {
        if (frame == null) return
        if (frame.isObject) {
            frame.expectingKey = true
            frame.currentKey = null
        } else {
            frame.index++
        }
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    private fun skipLiteral(): Boolean {
        val start = pos
        while (pos < text.length && text[pos] !in ",}] \t\n\r") pos++
        return pos > start
    }

    /** Decoded string contents, or null on unterminated/malformed input. */
    private fun readString(): String? {
        // text[pos] == '"'
        pos++
        val sb = StringBuilder()
        while (pos < text.length) {
            when (val c = text[pos++]) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= text.length) return null
                    when (val esc = text[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) return null
                            val hex = text.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> return null
                    }
                }
                else -> sb.append(c)
            }
            // A single key longer than this cannot be a schema field; keep
            // scanning for structure but stop accumulating its value.
            if (sb.length > MAX_KEY_CHARS) {
                return finishLongString(sb)
            }
        }
        return null
    }

    private fun finishLongString(sb: StringBuilder): String? {
        var escaped = false
        while (pos < text.length) {
            val c = text[pos++]
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == '"') {
                return sb.toString()
            }
        }
        return null
    }

    private companion object {
        const val MAX_SCAN_DEPTH = 512
        const val MAX_KEY_CHARS = 4096
    }
}

/**
 * Bounded error/warning accumulation. Past the caps, entries are counted
 * (not stored) and [report] appends an explicit truncation marker, so a
 * hostile file cannot grow the report without bound and truncation is
 * never silent. Paths/messages are length-capped for the same reason.
 */
internal class ErrorBag {
    val errors = mutableListOf<ValidationError>()
    val warnings = mutableListOf<ValidationError>()
    private var suppressedErrors = 0
    private var suppressedWarnings = 0

    /** True once the error cap is hit: further validation cannot change the outcome. */
    val saturated: Boolean get() = errors.size >= MAX_ERRORS

    fun err(code: String, path: String, message: String) {
        if (errors.size < MAX_ERRORS) {
            errors += ValidationError(code, path.take(MAX_PATH_CHARS), message.take(MAX_MESSAGE_CHARS))
        } else {
            suppressedErrors++
        }
    }

    fun warn(code: String, path: String, message: String) {
        if (warnings.size < MAX_WARNINGS) {
            warnings += ValidationError(code, path.take(MAX_PATH_CHARS), message.take(MAX_MESSAGE_CHARS))
        } else {
            suppressedWarnings++
        }
    }

    fun report(): ValidationReport {
        val allErrors = if (suppressedErrors > 0) {
            errors + ValidationError(
                ContractCodes.ERRORS_TRUNCATED, "$",
                "$suppressedErrors further error(s) suppressed after the first $MAX_ERRORS.",
            )
        } else {
            errors.toList()
        }
        val allWarnings = if (suppressedWarnings > 0) {
            warnings + ValidationError(
                ContractCodes.WARNINGS_TRUNCATED, "$",
                "$suppressedWarnings further warning(s) suppressed after the first $MAX_WARNINGS.",
            )
        } else {
            warnings.toList()
        }
        return ValidationReport(allErrors, allWarnings)
    }

    private companion object {
        const val MAX_ERRORS = 500
        const val MAX_WARNINGS = 200
        const val MAX_PATH_CHARS = 512
        const val MAX_MESSAGE_CHARS = 1024
    }
}

// Typed accessors: wrong JSON type reads as absent; validators report it.
// Strict typing: a JSON string "2"/"true" is NOT a number/boolean here —
// kotlinx booleanOrNull/doubleOrNull parse string content, which would let
// `"difficulty":"2"` pass strict checks.
internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
internal fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

internal fun JsonObject.stringOrNull(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    return if (p.isString) p.contentOrNull else null
}

internal fun JsonObject.boolOrNull(key: String): Boolean? {
    val p = this[key] as? JsonPrimitive ?: return null
    return if (p.isString) null else p.booleanOrNull
}

internal fun JsonObject.doubleOrNull(key: String): Double? {
    val p = this[key] as? JsonPrimitive ?: return null
    return if (p.isString) null else p.doubleOrNull
}

/** Strict numeric read of an element: JSON numbers only, never strings. */
internal fun JsonElement?.asStrictDoubleOrNull(): Double? {
    val p = this as? JsonPrimitive ?: return null
    return if (p.isString) null else p.doubleOrNull
}

internal fun JsonElement?.asStringOrNull(): String? {
    val p = this as? JsonPrimitive ?: return null
    return if (p.isString) p.contentOrNull else null
}

/** Answer coercion: string|boolean|number -> string (web parity). */
internal fun JsonElement?.asAnswerString(): String? {
    val p = this as? JsonPrimitive ?: return null
    return p.contentOrNull
}
