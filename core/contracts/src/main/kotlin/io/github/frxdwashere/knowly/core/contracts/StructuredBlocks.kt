package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.BlockChoiceQuestion
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.CalloutTone
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.QuestionId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Typed block payload conversion: wire `content` object <-> model
 * [ContentBlockData] for the 10 structured block types. Total and
 * tolerant — damaged sub-entries are skipped/defaulted, never thrown —
 * because backup restore feeds it unvalidated shapes. Strict shape
 * validation already happened upstream in [StrictImportParser] for
 * authored import; unknown sub-fields inside `content` are preserved by
 * the data layer's verbatim content_json, not by this typed view.
 */

fun contentBlockDataFromJson(type: BlockType?, content: JsonObject?): ContentBlockData? {
    if (type == null) {
        return content?.let { ContentBlockData.Unknown(it.toString()) }
    }
    if (!type.isStructured) return null
    if (content == null) return ContentBlockData.Unknown("{}")
    return when (type) {
        BlockType.TIMELINE -> ContentBlockData.Timeline(
            events = content.objects("events").mapNotNull { event ->
                val label = event.stringOrNull("label") ?: return@mapNotNull null
                ContentBlockData.Timeline.Event(
                    date = event.stringOrNull("date") ?: "",
                    label = label,
                    detail = event.stringOrNull("detail"),
                )
            },
        )
        BlockType.WORKED_PROBLEM -> ContentBlockData.WorkedProblem(
            problem = content.stringOrNull("problem") ?: "",
            hint = content.stringOrNull("hint"),
            steps = content.objects("steps").mapNotNull { step ->
                val body = step.stringOrNull("body") ?: return@mapNotNull null
                ContentBlockData.WorkedProblem.Step(step.stringOrNull("title"), body)
            },
            answer = content.stringOrNull("answer"),
        )
        BlockType.COMPARISON_TABLE -> ContentBlockData.ComparisonTable(
            columns = content.stringList("columns"),
            rows = content.objects("rows").map { row ->
                ContentBlockData.ComparisonTable.Row(
                    label = row.stringOrNull("label") ?: "",
                    cells = row.stringList("cells"),
                )
            },
        )
        BlockType.FLOWCHART -> ContentBlockData.Flowchart(
            steps = content.objects("steps").mapNotNull { step ->
                val label = step.stringOrNull("label") ?: return@mapNotNull null
                ContentBlockData.Flowchart.Step(
                    label = label,
                    kind = step.stringOrNull("kind"),
                    detail = step.stringOrNull("detail"),
                    branch = step.stringOrNull("branch"),
                )
            },
        )
        BlockType.CHART -> ContentBlockData.Chart(
            chartType = content.stringOrNull("chartType") ?: "bar",
            labels = content.stringList("labels"),
            values = (content["values"] as? JsonArray)?.mapNotNull { el ->
                (el as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            } ?: emptyList(),
            unit = content.stringOrNull("unit"),
            questions = choiceQuestions(content),
        )
        BlockType.READING_PASSAGE -> ContentBlockData.ReadingPassage(
            passage = content.stringOrNull("passage") ?: "",
            lineOffset = content.intOrNull("lineOffset"),
            questions = choiceQuestions(content),
        )
        BlockType.VOCABULARY -> ContentBlockData.Vocabulary(
            entries = content.objects("entries").mapNotNull { entry ->
                val word = entry.stringOrNull("word") ?: return@mapNotNull null
                ContentBlockData.Vocabulary.Entry(
                    word = word,
                    pronunciation = entry.stringOrNull("pronunciation"),
                    definition = entry.stringOrNull("definition") ?: "",
                    example = entry.stringOrNull("example"),
                )
            },
        )
        BlockType.FORMULA -> ContentBlockData.Formula(
            latex = content.stringOrNull("latex") ?: "",
            variables = content.objects("variables").mapNotNull { variable ->
                val symbol = variable.stringOrNull("symbol") ?: return@mapNotNull null
                ContentBlockData.Formula.Variable(
                    symbol,
                    variable.stringOrNull("meaning") ?: "",
                )
            },
            example = content.stringOrNull("example"),
        )
        BlockType.MIND_MAP -> ContentBlockData.MindMap(
            center = content.stringOrNull("center") ?: "",
            branches = content.objects("branches").mapNotNull { branch ->
                val label = branch.stringOrNull("label") ?: return@mapNotNull null
                ContentBlockData.MindMap.Branch(label, branch.stringList("children"))
            },
        )
        BlockType.SCENARIO -> ContentBlockData.Scenario(
            situation = content.stringOrNull("situation") ?: "",
            choices = content.objects("choices").mapNotNull { choice ->
                val label = choice.stringOrNull("label") ?: return@mapNotNull null
                ContentBlockData.Scenario.Choice(
                    label = label,
                    outcome = choice.stringOrNull("outcome") ?: "",
                    verdict = choice.stringOrNull("verdict"),
                )
            },
        )
        else -> null
    }
}

private fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { it.asStringOrNull() } ?: emptyList()

private fun JsonObject.intOrNull(key: String): Int? {
    val value = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        ?: return null
    return if (value.isFinite()) value.toInt() else null
}

private fun choiceQuestions(content: JsonObject): List<BlockChoiceQuestion> =
    content.objects("questions").mapNotNull { question ->
        val text = question.stringOrNull("question") ?: return@mapNotNull null
        BlockChoiceQuestion(
            question = text,
            options = question.stringList("options"),
            answer = question.stringOrNull("answer") ?: "",
            explanation = question.stringOrNull("explanation"),
            lineStart = question.intOrNull("lineStart"),
            lineEnd = question.intOrNull("lineEnd"),
        )
    }

/** Wire `content` object for typed [data]; nulls/empties omitted. */
fun contentBlockDataToJson(data: ContentBlockData): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fun put(key: String, value: String?) {
        value?.let { fields[key] = JsonPrimitive(it) }
    }
    fun putList(key: String, values: List<String>) {
        fields[key] = JsonArray(values.map { JsonPrimitive(it) })
    }
    fun obj(entries: Map<String, String?>): JsonObject = JsonObject(
        entries.mapNotNull { (key, value) -> value?.let { key to JsonPrimitive(it) } }
            .toMap(),
    )
    when (data) {
        is ContentBlockData.Timeline -> fields["events"] = JsonArray(
            data.events.map {
                obj(mapOf("date" to it.date, "label" to it.label, "detail" to it.detail))
            },
        )
        is ContentBlockData.WorkedProblem -> {
            put("problem", data.problem)
            put("hint", data.hint)
            fields["steps"] = JsonArray(
                data.steps.map { obj(mapOf("title" to it.title, "body" to it.body)) },
            )
            put("answer", data.answer)
        }
        is ContentBlockData.ComparisonTable -> {
            putList("columns", data.columns)
            fields["rows"] = JsonArray(
                data.rows.map { row ->
                    JsonObject(
                        mapOf(
                            "label" to JsonPrimitive(row.label),
                            "cells" to JsonArray(row.cells.map { JsonPrimitive(it) }),
                        ),
                    )
                },
            )
        }
        is ContentBlockData.Flowchart -> fields["steps"] = JsonArray(
            data.steps.map {
                obj(
                    mapOf(
                        "label" to it.label, "kind" to it.kind,
                        "detail" to it.detail, "branch" to it.branch,
                    ),
                )
            },
        )
        is ContentBlockData.Chart -> {
            put("chartType", data.chartType)
            putList("labels", data.labels)
            fields["values"] = JsonArray(data.values.map { JsonPrimitive(it) })
            put("unit", data.unit)
            if (data.questions.isNotEmpty()) {
                fields["questions"] = JsonArray(data.questions.map { choiceJson(it) })
            }
        }
        is ContentBlockData.ReadingPassage -> {
            put("passage", data.passage)
            data.lineOffset?.let { fields["lineOffset"] = JsonPrimitive(it) }
            if (data.questions.isNotEmpty()) {
                fields["questions"] = JsonArray(data.questions.map { choiceJson(it) })
            }
        }
        is ContentBlockData.Vocabulary -> fields["entries"] = JsonArray(
            data.entries.map {
                obj(
                    mapOf(
                        "word" to it.word, "pronunciation" to it.pronunciation,
                        "definition" to it.definition, "example" to it.example,
                    ),
                )
            },
        )
        is ContentBlockData.Formula -> {
            put("latex", data.latex)
            fields["variables"] = JsonArray(
                data.variables.map {
                    obj(mapOf("symbol" to it.symbol, "meaning" to it.meaning))
                },
            )
            put("example", data.example)
        }
        is ContentBlockData.MindMap -> {
            put("center", data.center)
            fields["branches"] = JsonArray(
                data.branches.map { branch ->
                    JsonObject(
                        mapOf(
                            "label" to JsonPrimitive(branch.label),
                            "children" to JsonArray(
                                branch.children.map { JsonPrimitive(it) },
                            ),
                        ),
                    )
                },
            )
        }
        is ContentBlockData.Scenario -> {
            put("situation", data.situation)
            fields["choices"] = JsonArray(
                data.choices.map {
                    obj(
                        mapOf(
                            "label" to it.label, "outcome" to it.outcome,
                            "verdict" to it.verdict,
                        ),
                    )
                },
            )
        }
        is ContentBlockData.Unknown ->
            return JsonSupport.parseOrNull(data.rawJson) as? JsonObject
                ?: JsonObject(emptyMap())
    }
    return JsonObject(fields)
}

private fun choiceJson(question: BlockChoiceQuestion): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["question"] = JsonPrimitive(question.question)
    fields["options"] = JsonArray(question.options.map { JsonPrimitive(it) })
    fields["answer"] = JsonPrimitive(question.answer)
    question.explanation?.let { fields["explanation"] = JsonPrimitive(it) }
    question.lineStart?.let { fields["lineStart"] = JsonPrimitive(it) }
    question.lineEnd?.let { fields["lineEnd"] = JsonPrimitive(it) }
    return JsonObject(fields)
}

/** Authored block DTO -> model block with its resolved [blockId]. */
fun BlockDto.toModel(blockId: String): ContentBlock {
    val blockType = BlockType.fromWireName(type)
    return ContentBlock(
        id = BlockId(blockId),
        type = blockType,
        typeName = type,
        markdown = markdown,
        highlightedText = highlightedText,
        tone = tone?.let { CalloutTone.fromWireName(it) },
        title = title,
        url = url,
        alt = alt,
        caption = caption,
        questionId = questionId?.let { QuestionId(it) },
        deckId = deckId?.let { DeckId(it) },
        data = contentBlockDataFromJson(blockType, content),
    )
}
