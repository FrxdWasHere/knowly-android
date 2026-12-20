package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.contentBlockDataFromJson
import io.github.frxdwashere.knowly.core.model.BlockChoiceQuestion
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Typed structured-block form model <-> stored model / authored JSON.
 *
 * Every structured block type edits through its bespoke native form
 * over [BlockContentDraft]; this file is the only place that knows
 * the wire shape. [structuredBlockTemplate] remains the validated
 * seed for a new block (parsed into the form model, never shown as
 * JSON) and the import fallback shape for content that arrives as
 * JSON (Forge/import), which is parsed into the same form model when
 * the author opens it for editing. Unknown/future block types have
 * no form: their payload is preserved verbatim in
 * [BlockDraft.contentJson] and validation reports the unknown type.
 */

/** Stored typed payload -> form model; null for unknown payloads. */
fun ContentBlockData.toContentDraft(): BlockContentDraft? = when (this) {
    is ContentBlockData.Timeline -> BlockContentDraft(
        timelineEvents = events.map {
            TimelineEventDraft(it.date, it.label, it.detail ?: "")
        },
    )
    is ContentBlockData.WorkedProblem -> BlockContentDraft(
        problem = problem,
        hint = hint ?: "",
        workedSteps = steps.map { WorkedStepDraft(it.title ?: "", it.body) },
        workedAnswer = answer ?: "",
    )
    is ContentBlockData.ComparisonTable -> BlockContentDraft(
        tableColumns = columns,
        tableRows = rows.map { row ->
            TableRowDraft(
                label = row.label,
                // Pad to the column count so the form grid is aligned;
                // strict import only warns about short rows.
                cells = List(columns.size) { i -> row.cells.getOrElse(i) { "" } },
            )
        },
    )
    is ContentBlockData.Flowchart -> BlockContentDraft(
        flowSteps = steps.map {
            FlowStepDraft(
                label = it.label,
                kind = it.kind ?: "",
                detail = it.detail ?: "",
                branch = it.branch ?: "",
            )
        },
    )
    is ContentBlockData.Chart -> BlockContentDraft(
        chartType = chartType,
        chartPoints = labels.mapIndexed { index, label ->
            ChartPointDraft(
                label = label,
                value = values.getOrNull(index)?.let { formatChartValue(it) } ?: "",
            )
        },
        chartUnit = unit ?: "",
        chartQuestions = questions.map { it.toDraft() },
    )
    is ContentBlockData.ReadingPassage -> BlockContentDraft(
        passage = passage,
        lineOffset = lineOffset?.toString() ?: "",
        passageQuestions = questions.map { it.toDraft() },
    )
    is ContentBlockData.Vocabulary -> BlockContentDraft(
        vocabEntries = entries.map {
            VocabEntryDraft(
                word = it.word,
                pronunciation = it.pronunciation ?: "",
                definition = it.definition,
                example = it.example ?: "",
            )
        },
    )
    is ContentBlockData.Formula -> BlockContentDraft(
        latex = latex,
        formulaVariables = variables.map {
            FormulaVariableDraft(it.symbol, it.meaning)
        },
        formulaExample = example ?: "",
    )
    is ContentBlockData.MindMap -> BlockContentDraft(
        mindMapCenter = center,
        mindMapBranches = branches.map {
            MindMapBranchDraft(it.label, it.children)
        },
    )
    is ContentBlockData.Scenario -> BlockContentDraft(
        scenarioSituation = situation,
        scenarioChoices = choices.map {
            ScenarioChoiceDraft(it.label, it.outcome, it.verdict ?: "")
        },
    )
    is ContentBlockData.Unknown -> null
}

private fun BlockChoiceQuestion.toDraft(): ChoiceQuestionDraft =
    ChoiceQuestionDraft(
        question = question,
        options = options.ifEmpty { listOf("", "") },
        answer = answer,
        explanation = explanation ?: "",
        lineStart = lineStart?.toString() ?: "",
        lineEnd = lineEnd?.toString() ?: "",
    )

/** Chart value as form text: 2.0 -> "2", 2.5 -> "2.5". */
fun formatChartValue(value: Double): String =
    if (value.isFinite() && value % 1.0 == 0.0 &&
        value >= Long.MIN_VALUE.toDouble() && value <= Long.MAX_VALUE.toDouble()
    ) {
        value.toLong().toString()
    } else {
        value.toString()
    }

/**
 * Parse a structured `content` object (template, legacy recovered
 * draft, imported payload) into the form model. Tolerant like the
 * stored-model conversion; null when the type is not structured or
 * the payload is not an object.
 */
fun blockContentFromJson(type: String, content: JsonObject?): BlockContentDraft? {
    val blockType = BlockType.fromWireName(type) ?: return null
    if (!blockType.isStructured || content == null) return null
    return contentBlockDataFromJson(blockType, content)?.toContentDraft()
}

fun blockContentFromJsonText(type: String, jsonText: String): BlockContentDraft? {
    if (jsonText.isBlank()) return null
    val parsed = runCatching {
        Json.parseToJsonElement(jsonText) as? JsonObject
    }.getOrNull() ?: return null
    return blockContentFromJson(type, parsed)
}

/**
 * Starting form content for a new structured block, seeded from the
 * validated template so a fresh block is strict-valid by shape.
 * Null for core/unknown types (they have no structured payload).
 */
fun defaultBlockContent(type: String): BlockContentDraft? =
    if (type in STRUCTURED_BLOCK_TYPES) {
        blockContentFromJsonText(type, structuredBlockTemplate(type))
    } else {
        null
    }

/**
 * The form content a block editor should show/edit: the typed
 * [BlockDraft.content] when present, else the legacy/import payload
 * parsed into the form model, else the validated template seed.
 * Null only for core and unknown types.
 */
fun BlockDraft.effectiveContent(): BlockContentDraft? {
    if (type !in STRUCTURED_BLOCK_TYPES) return null
    content?.let { return it }
    blockContentFromJsonText(type, contentJson)?.let { return it }
    return defaultBlockContent(type)
}

/** Copy with the form content set (legacy JSON fallback cleared). */
fun BlockDraft.withContent(newContent: BlockContentDraft): BlockDraft =
    copy(content = newContent, contentJson = "")

/**
 * Form model -> authored `content` object for [type]. Only the
 * type's own fields are emitted, blank optionals are omitted (never
 * JSON null), and numbers are emitted as numbers. Validation is the
 * authority on whether the values are acceptable; this mapping never
 * invents or drops a non-blank value.
 */
fun BlockContentDraft.toContentJson(type: String): JsonObject = when (type) {
    "timeline" -> buildJsonObject {
        put("events", buildJsonArray {
            timelineEvents.forEach { event ->
                add(buildJsonObject {
                    put("date", event.date)
                    put("label", event.label)
                    if (event.detail.isNotBlank()) put("detail", event.detail)
                })
            }
        })
    }
    "worked-problem" -> buildJsonObject {
        put("problem", problem)
        if (hint.isNotBlank()) put("hint", hint)
        put("steps", buildJsonArray {
            workedSteps.forEach { step ->
                add(buildJsonObject {
                    if (step.title.isNotBlank()) put("title", step.title)
                    put("body", step.body)
                })
            }
        })
        if (workedAnswer.isNotBlank()) put("answer", workedAnswer)
    }
    "comparison-table" -> buildJsonObject {
        put("columns", stringArrayJson(tableColumns))
        put("rows", buildJsonArray {
            tableRows.forEach { row ->
                add(buildJsonObject {
                    put("label", row.label)
                    put(
                        "cells",
                        stringArrayJson(
                            List(tableColumns.size) { i ->
                                row.cells.getOrElse(i) { "" }
                            },
                        ),
                    )
                })
            }
        })
    }
    "flowchart" -> buildJsonObject {
        put("steps", buildJsonArray {
            flowSteps.forEach { step ->
                add(buildJsonObject {
                    put("label", step.label)
                    if (step.kind.isNotBlank()) put("kind", step.kind)
                    if (step.detail.isNotBlank()) put("detail", step.detail)
                    if (step.branch.isNotBlank()) put("branch", step.branch)
                })
            }
        })
    }
    "chart" -> buildJsonObject {
        put("chartType", chartType)
        put("labels", stringArrayJson(chartPoints.map { it.label }))
        put("values", buildJsonArray {
            chartPoints.forEach { point ->
                // Invalid text stays a string so strict validation
                // reports it instead of the mapping hiding it; the
                // editor's own validation blocks save before that.
                val number = point.value.trim().toDoubleOrNull()
                    ?.takeIf { it.isFinite() }
                if (number != null) {
                    // Integral values emit as integers (1, not 1.0),
                    // matching authored/template JSON.
                    if (number % 1.0 == 0.0 &&
                        number in -9.007199254740992E15..9.007199254740992E15
                    ) {
                        add(JsonPrimitive(number.toLong()))
                    } else {
                        add(JsonPrimitive(number))
                    }
                } else {
                    add(JsonPrimitive(point.value))
                }
            }
        })
        if (chartUnit.isNotBlank()) put("unit", chartUnit)
        if (chartQuestions.isNotEmpty()) {
            put("questions", choiceQuestionsJson(chartQuestions, withLines = false))
        }
    }
    "reading-passage" -> buildJsonObject {
        put("passage", passage)
        lineOffset.trim().toIntOrNull()?.let { put("lineOffset", it) }
        if (passageQuestions.isNotEmpty()) {
            put("questions", choiceQuestionsJson(passageQuestions, withLines = true))
        }
    }
    "vocabulary" -> buildJsonObject {
        put("entries", buildJsonArray {
            vocabEntries.forEach { entry ->
                add(buildJsonObject {
                    put("word", entry.word)
                    if (entry.pronunciation.isNotBlank()) {
                        put("pronunciation", entry.pronunciation)
                    }
                    put("definition", entry.definition)
                    if (entry.example.isNotBlank()) put("example", entry.example)
                })
            }
        })
    }
    "formula" -> buildJsonObject {
        put("latex", latex)
        if (formulaVariables.isNotEmpty()) {
            put("variables", buildJsonArray {
                formulaVariables.forEach { variable ->
                    add(buildJsonObject {
                        put("symbol", variable.symbol)
                        put("meaning", variable.meaning)
                    })
                }
            })
        }
        if (formulaExample.isNotBlank()) put("example", formulaExample)
    }
    "mind-map" -> buildJsonObject {
        put("center", mindMapCenter)
        put("branches", buildJsonArray {
            mindMapBranches.forEach { branch ->
                add(buildJsonObject {
                    put("label", branch.label)
                    put("children", stringArrayJson(branch.children))
                })
            }
        })
    }
    "scenario" -> buildJsonObject {
        put("situation", scenarioSituation)
        put("choices", buildJsonArray {
            scenarioChoices.forEach { choice ->
                add(buildJsonObject {
                    put("label", choice.label)
                    put("outcome", choice.outcome)
                    if (choice.verdict.isNotBlank()) put("verdict", choice.verdict)
                })
            }
        })
    }
    else -> buildJsonObject { }
}

private fun choiceQuestionsJson(
    questions: List<ChoiceQuestionDraft>,
    withLines: Boolean,
): JsonArray = buildJsonArray {
    questions.forEach { q ->
        add(buildJsonObject {
            put("question", q.question)
            put("options", stringArrayJson(q.options))
            put("answer", q.answer)
            if (q.explanation.isNotBlank()) put("explanation", q.explanation)
            if (withLines) {
                q.lineStart.trim().toIntOrNull()?.let { put("lineStart", it) }
                q.lineEnd.trim().toIntOrNull()?.let { put("lineEnd", it) }
            }
        })
    }
}

private fun stringArrayJson(values: List<String>): JsonArray =
    buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

/**
 * Seeds [type]'s fields from the validated template when they are
 * still empty, preserving every other type's fields so switching
 * block types back and forth does not destroy authored content.
 */
fun BlockContentDraft.seededFor(type: String): BlockContentDraft {
    val seed = defaultBlockContent(type) ?: return this
    return when (type) {
        "timeline" ->
            if (timelineEvents.isEmpty()) copy(timelineEvents = seed.timelineEvents) else this
        "worked-problem" ->
            if (problem.isBlank() && workedSteps.isEmpty()) {
                copy(
                    problem = seed.problem, hint = seed.hint,
                    workedSteps = seed.workedSteps,
                    workedAnswer = seed.workedAnswer,
                )
            } else {
                this
            }
        "comparison-table" ->
            if (tableColumns.isEmpty() && tableRows.isEmpty()) {
                copy(tableColumns = seed.tableColumns, tableRows = seed.tableRows)
            } else {
                this
            }
        "flowchart" ->
            if (flowSteps.isEmpty()) copy(flowSteps = seed.flowSteps) else this
        "chart" ->
            if (chartPoints.isEmpty()) {
                copy(
                    chartType = chartType.ifBlank { seed.chartType },
                    chartPoints = seed.chartPoints,
                    chartUnit = chartUnit.ifBlank { seed.chartUnit },
                    chartQuestions = chartQuestions.ifEmpty { seed.chartQuestions },
                )
            } else {
                this
            }
        "reading-passage" ->
            if (passage.isBlank()) {
                copy(
                    passage = seed.passage,
                    lineOffset = lineOffset.ifBlank { seed.lineOffset },
                    passageQuestions = passageQuestions
                        .ifEmpty { seed.passageQuestions },
                )
            } else {
                this
            }
        "vocabulary" ->
            if (vocabEntries.isEmpty()) copy(vocabEntries = seed.vocabEntries) else this
        "formula" ->
            if (latex.isBlank()) {
                copy(
                    latex = seed.latex,
                    formulaVariables = formulaVariables
                        .ifEmpty { seed.formulaVariables },
                    formulaExample = formulaExample.ifBlank { seed.formulaExample },
                )
            } else {
                this
            }
        "mind-map" ->
            if (mindMapCenter.isBlank() && mindMapBranches.isEmpty()) {
                copy(
                    mindMapCenter = seed.mindMapCenter,
                    mindMapBranches = seed.mindMapBranches,
                )
            } else {
                this
            }
        "scenario" ->
            if (scenarioSituation.isBlank() && scenarioChoices.isEmpty()) {
                copy(
                    scenarioSituation = seed.scenarioSituation,
                    scenarioChoices = seed.scenarioChoices,
                )
            } else {
                this
            }
        else -> this
    }
}
