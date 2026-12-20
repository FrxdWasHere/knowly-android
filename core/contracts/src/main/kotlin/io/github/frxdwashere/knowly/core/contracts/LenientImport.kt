package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lenient structured import: the existing-content compatibility regime.
 *
 * Fred's ruling (2026-12-20): all existing Knowly content must import.
 * Roughly 165 existing MC/MS/TF questions lack `tutor.whyCorrect` (and
 * complete whyWrong coverage), and shipped decks have carried
 * `"whyCorrect": null` on question types where the key is forbidden.
 * Strict generator validation ([StrictImportParser.parse]) keeps
 * rejecting all of that — generated content must still meet the frozen
 * contract. This parser is the import path for files that already exist:
 *
 * - missing/blank `tutor.whyCorrect` on MC/MS/TF: warning, question
 *   imports without a tutor explanation (never fabricated);
 * - incomplete/stale/duplicate/correct-option whyWrong: warning, entries
 *   kept as authored;
 * - `"whyCorrect": null`, blank whyCorrect, and whyCorrect on a
 *   non-MC/MS/TF question: key deleted (repair), warning per path;
 * - `"whyWrong": null`: key deleted, warning.
 *
 * Everything else is exactly as strict as [StrictImportParser]: unknown
 * fields, other JSON nulls, dangling checkpoints, non-verbatim
 * highlights, duplicate keys/ids and size caps are still errors, and
 * import stays all-or-nothing per file.
 *
 * Impact to know: content imported this way re-exports losslessly in a
 * backup, but a single-deck/module/course strict export of it will not
 * pass [StrictImportParser] until the tutor explanations are authored.
 * It re-imports through this lenient path.
 */
object LenientImportParser {

    private val whyCorrectTypes = setOf(
        QuestionType.MULTIPLE_CHOICE.wireName,
        QuestionType.MULTIPLE_SELECT.wireName,
        QuestionType.TRUE_FALSE.wireName,
    )

    fun parse(bytes: ByteArray): StrictImportResult {
        // Size cap first, on raw bytes, exactly like strict import.
        if (bytes.size > 50L * 1024 * 1024) return StrictImportParser.parse(bytes)
        return parse(String(bytes, Charsets.UTF_8))
    }

    fun parse(text: String): StrictImportResult {
        // Duplicate keys are never repaired away: preprocessing would
        // collapse them last-wins and could hide a null whyCorrect.
        if (JsonSupport.duplicateKeys(text).isNotEmpty()) {
            return StrictImportParser.parseLenientTutor(text)
        }
        val root = JsonSupport.parseOrNull(text)
            ?: return StrictImportParser.parseLenientTutor(text)
        val scan = JsonSupport.scanTree(root, 64, 2_000_000)
        if (scan.depthExceeded || scan.nodeBudgetExceeded) {
            return StrictImportParser.parseLenientTutor(text)
        }
        val repairs = mutableListOf<ValidationError>()
        val repaired = try {
            repair(root, "$", repairs)
        } catch (e: StackOverflowError) {
            return StrictImportParser.parseLenientTutor(text)
        }
        val result = StrictImportParser.parseLenientTutor(repaired.toString())
        if (repairs.isEmpty()) return result
        return result.copy(
            report = result.report.copy(
                warnings = repairs + result.report.warnings,
            ),
        )
    }

    /**
     * Delete unusable tutor keys. Only objects that look like questions
     * (string `type` + object `tutor`) are touched; a `tutor` key
     * anywhere else is left for strict unknown-field validation.
     */
    private fun repair(
        element: JsonElement,
        path: String,
        repairs: MutableList<ValidationError>,
    ): JsonElement = when (element) {
        is JsonArray -> JsonArray(
            element.mapIndexed { index, child ->
                repair(child, "$path[$index]", repairs)
            },
        )
        is JsonObject -> {
            val typeName = element.stringOrNull("type")
            val tutor = element["tutor"] as? JsonObject
            val fields = LinkedHashMap<String, JsonElement>()
            for ((key, value) in element) {
                val childPath = JsonSupport.child(path, key)
                if (key == "tutor" && typeName != null && tutor != null) {
                    fields[key] = repairTutor(tutor, typeName, childPath, repairs)
                } else {
                    fields[key] = repair(value, childPath, repairs)
                }
            }
            JsonObject(fields)
        }
        else -> element
    }

    private fun repairTutor(
        tutor: JsonObject,
        typeName: String,
        path: String,
        repairs: MutableList<ValidationError>,
    ): JsonObject {
        val fields = LinkedHashMap<String, JsonElement>()
        for ((key, value) in tutor) {
            val childPath = "$path.$key"
            when {
                key == "whyCorrect" && value is JsonNull -> repairs += ValidationError(
                    ContractCodes.WHYCORRECT_REPAIRED, childPath,
                    "Deleted \"whyCorrect\": null; the key must be absent, not null.",
                )
                key == "whyCorrect" &&
                    (value as? JsonPrimitive)?.takeIf { it.isString }
                        ?.content.isNullOrBlank() &&
                    value is JsonPrimitive && value.isString -> repairs += ValidationError(
                    ContractCodes.WHYCORRECT_REPAIRED, childPath,
                    "Deleted blank whyCorrect; imported without a tutor explanation.",
                )
                key == "whyCorrect" && typeName !in whyCorrectTypes -> {
                    repairs += ValidationError(
                        ContractCodes.WHYCORRECT_REPAIRED, childPath,
                        "Deleted whyCorrect on a $typeName question; it only " +
                            "belongs on multiple-choice, multiple-select and true-false.",
                    )
                }
                key == "whyWrong" && value is JsonNull -> repairs += ValidationError(
                    ContractCodes.WHYCORRECT_REPAIRED, childPath,
                    "Deleted \"whyWrong\": null; the key must be absent, not null.",
                )
                else -> fields[key] = repair(value, childPath, repairs)
            }
        }
        return JsonObject(fields)
    }
}
