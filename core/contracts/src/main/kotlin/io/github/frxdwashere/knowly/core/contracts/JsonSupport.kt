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

    /** Iterative depth so hostile nesting cannot overflow the stack. */
    fun depth(root: JsonElement): Int {
        var max = 0
        val stack = ArrayDeque<Pair<JsonElement, Int>>()
        stack.addLast(root to 1)
        while (stack.isNotEmpty()) {
            val (el, d) = stack.removeLast()
            if (d > max) max = d
            when (el) {
                is JsonObject -> el.values.forEach { stack.addLast(it to d + 1) }
                is JsonArray -> el.forEach { stack.addLast(it to d + 1) }
                else -> Unit
            }
        }
        return max
    }

    fun child(path: String, key: String): String = "$path.$key"
    fun index(path: String, i: Int): String = "$path[$i]"

    /** Recursive null hunt: every JSON null anywhere, capped report. */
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
}

internal class ErrorBag {
    val errors = mutableListOf<ValidationError>()
    val warnings = mutableListOf<ValidationError>()

    fun err(code: String, path: String, message: String) {
        if (errors.size < 500) errors += ValidationError(code, path, message)
    }

    fun warn(code: String, path: String, message: String) {
        if (warnings.size < 200) warnings += ValidationError(code, path, message)
    }

    fun report(): ValidationReport = ValidationReport(errors.toList(), warnings.toList())
}

// Typed accessors: wrong JSON type reads as absent; validators report it.
internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
internal fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

internal fun JsonObject.stringOrNull(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    return if (p.isString) p.contentOrNull else null
}

internal fun JsonObject.boolOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.doubleOrNull(key: String): Double? =
    (this[key] as? JsonPrimitive)?.doubleOrNull

internal fun JsonElement?.asStringOrNull(): String? {
    val p = this as? JsonPrimitive ?: return null
    return if (p.isString) p.contentOrNull else null
}

/** Answer coercion: string|boolean|number -> string (web parity). */
internal fun JsonElement?.asAnswerString(): String? {
    val p = this as? JsonPrimitive ?: return null
    return p.contentOrNull
}
