package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.TutorNotes
import io.github.frxdwashere.knowly.core.model.WhyWrong
import io.github.frxdwashere.knowly.data.library.DeckContentUpdate
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Draft <-> stored-model / authored-JSON mapping.
 *
 * New artifacts and module/course/cheat-sheet edits save through the
 * repository's real import pipeline (preview + confirm), so the
 * authored JSON built here must satisfy the strict contract's shape
 * rules: no JSON nulls anywhere (blank optional fields are omitted,
 * never emitted as null/""), no cross-type fields, tutor.whyCorrect
 * only on multiple-choice / multiple-select / true-false,
 * highlightedText as a list. Deck edits save through the repository
 * `updateDeck` API ([DeckDraft.toDeckContentUpdate]), which preserves
 * colour/labels/linked modules/favourite/learning path/study state
 * the authored format cannot carry.
 *
 * Structured blocks map through the typed [BlockContentDraft] form
 * model; [structuredBlockTemplate] is only the validated seed for a
 * new block (and the import fallback shape), never an editing surface.
 */

private val prettyJson = Json { prettyPrint = true }

fun JsonElement.toPrettyJson(): String = prettyJson.encodeToString(JsonElement.serializer(), this)

// ------------------------------------------------------- model -> draft

fun Question.toDraft(): QuestionDraft = QuestionDraft(
    id = id.value,
    type = type.wireName,
    question = question,
    answer = answer,
    difficulty = difficulty.wireName,
    options = options.ifEmpty { listOf("", "", "", "") },
    correctOptions = correctOptions,
    items = items.ifEmpty { listOf("", "") },
    pairs = pairs.map { PairDraft(it.left, it.right) }
        .ifEmpty { listOf(PairDraft(), PairDraft()) },
    blanks = blanks.ifEmpty { listOf("") },
    wordBank = wordBank.ifEmpty { listOf("", "", "") },
    explanation = explanation ?: "",
    incorrectExplanation = incorrectExplanation ?: "",
    concept = concept ?: "",
    hint = hint ?: "",
    tags = tags,
    tutorSimple = tutor?.simple ?: "",
    tutorWhyCorrect = tutor?.whyCorrect ?: "",
    tutorMnemonic = tutor?.mnemonic ?: "",
    tutorExample = tutor?.example ?: "",
    tutorWhyWrong = tutor?.whyWrong.orEmpty().map { WhyWrongDraft(it.option, it.why) },
)

fun Deck.toDraft(): DeckDraft = DeckDraft(
    existingDeckId = id.value,
    title = title,
    subject = subject,
    description = description ?: "",
    tags = tags,
    isSTEM = isSTEM,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    questions = questions.map { it.toDraft() }.ifEmpty { listOf(QuestionDraft()) },
    // Disclosure only: updateDeck preserves the stored values.
    color = color,
    labelIds = labelIds,
    linkedModuleIds = linkedModuleIds,
    favorite = favorite,
)

fun ContentBlock.toDraft(): BlockDraft = BlockDraft(
    id = id.value,
    type = typeName.ifBlank { type?.wireName ?: "markdown" },
    title = title ?: "",
    markdown = markdown ?: "",
    highlightedText = highlightedText,
    tone = tone?.wireName ?: "",
    url = url ?: "",
    alt = alt ?: "",
    caption = caption ?: "",
    questionId = questionId?.value ?: "",
    deckId = deckId?.value ?: "",
    content = data?.toContentDraft(),
    // Unknown/future payloads have no form yet: preserve verbatim.
    contentJson = (data as? ContentBlockData.Unknown)?.rawJson ?: "",
)

fun StudyModule.toDraft(): ModuleDraft = ModuleDraft(
    id = id.value,
    isExisting = true,
    title = title,
    subject = subject,
    description = description ?: "",
    difficulty = difficulty,
    emoji = emoji,
    color = color,
    tags = tags,
    isSTEM = isSTEM,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    objectives = objectives,
    estimatedMinutes = formatMinutes(estimatedMinutes),
    blocks = blocks.map { it.toDraft() }.ifEmpty { listOf(BlockDraft()) },
    questions = questions.map { it.toDraft() },
    linkedDeckIds = linkedDeckIds.map { it.value },
    labelIds = labelIds,
    favorite = favorite,
    archived = archived,
    notes = notes,
    notebookId = notebookId,
    createdAtMs = createdAtMs.takeIf { it > 0L },
)

fun Assessment.toDraft(): AssessmentDraft = AssessmentDraft(
    id = id.value,
    title = title,
    passingScore = formatMinutes(passingScore),
    timeLimitMinutes = timeLimitMinutes?.let { formatMinutes(it) } ?: "",
    questions = questions.map { it.toDraft() },
)

fun Course.toDraft(): CourseDraft = CourseDraft(
    id = id.value,
    isExisting = true,
    title = title,
    subject = subject,
    description = description ?: "",
    level = level ?: "",
    emoji = emoji ?: "",
    color = color,
    tags = tags,
    isSTEM = isSTEM ?: false,
    needsEquations = needsEquations ?: false,
    needsGraphs = needsGraphs ?: false,
    objectives = objectives,
    estimatedMinutes = estimatedMinutes?.let { formatMinutes(it) } ?: "",
    sources = sources.map { SourceDraft(it.id, it.title, it.content) },
    modules = modules.map { module ->
        CourseModuleDraft(
            id = module.id.value,
            title = module.title,
            summary = module.summary ?: "",
            objectives = module.objectives,
            lessons = module.lessons.map { lesson ->
                LessonDraft(
                    id = lesson.id.value,
                    title = lesson.title,
                    summary = lesson.summary ?: "",
                    objectives = lesson.objectives,
                    estimatedMinutes = lesson.estimatedMinutes
                        ?.let { formatMinutes(it) } ?: "",
                    blocks = lesson.blocks.map { it.toDraft() }
                        .ifEmpty { listOf(BlockDraft()) },
                    questions = lesson.questions.map { it.toDraft() },
                    linkedDeckIds = lesson.linkedDeckIds.map { it.value },
                )
            }.ifEmpty { listOf(LessonDraft()) },
            quiz = module.quiz?.toDraft(),
            linkedDeckIds = module.linkedDeckIds.map { it.value },
        )
    }.ifEmpty { listOf(CourseModuleDraft()) },
    finalExam = finalExam?.toDraft(),
    linkedDeckIds = linkedDeckIds.map { it.value },
    labelIds = labelIds,
    favorite = favorite,
    archived = archived,
    createdAtMs = createdAtMs.takeIf { it > 0L },
)

fun CheatSheet.toDraft(): CheatSheetDraft = CheatSheetDraft(
    id = id.value,
    isExisting = true,
    title = title,
    subject = subject,
    color = color,
    sections = sections.map { section ->
        CheatSectionDraft(
            id = section.id.value,
            title = section.title,
            points = section.points.map { CheatPointDraft(it.id.value, it.text) }
                .ifEmpty { listOf(CheatPointDraft()) },
        )
    }.ifEmpty { listOf(CheatSectionDraft()) },
    createdAtMs = createdAtMs.takeIf { it > 0L },
)

private fun formatMinutes(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

// ------------------------------------------------- structured payloads

/** The 10 structured block types whose payload lives in `content`. */
val STRUCTURED_BLOCK_TYPES: Set<String> = setOf(
    "timeline", "worked-problem", "comparison-table", "flowchart", "chart",
    "reading-passage", "vocabulary", "formula", "mind-map", "scenario",
)

val ALL_BLOCK_TYPES: List<String> = listOf(
    "markdown", "callout", "example", "image", "checkpoint", "divider",
    "activity", "timeline", "worked-problem", "comparison-table",
    "flowchart", "chart", "reading-passage", "vocabulary", "formula",
    "mind-map", "scenario",
)

/** A valid-by-shape starting payload for a new structured block. */
fun structuredBlockTemplate(type: String): String {
    val obj = when (type) {
        "timeline" -> buildJsonObject {
            put("events", buildJsonArray {
                add(buildJsonObject {
                    put("date", "2026")
                    put("label", "First event")
                })
                add(buildJsonObject {
                    put("date", "2027")
                    put("label", "Second event")
                })
            })
        }
        "worked-problem" -> buildJsonObject {
            put("problem", "Problem statement")
            put("steps", buildJsonArray {
                add(buildJsonObject { put("body", "First step") })
            })
            put("answer", "Answer")
        }
        "comparison-table" -> buildJsonObject {
            put("columns", buildJsonArray { add(JsonPrimitive("A")); add(JsonPrimitive("B")) })
            put("rows", buildJsonArray {
                add(buildJsonObject {
                    put("label", "Row")
                    put("cells", buildJsonArray {
                        add(JsonPrimitive("")); add(JsonPrimitive(""))
                    })
                })
            })
        }
        "flowchart" -> buildJsonObject {
            put("steps", buildJsonArray {
                add(buildJsonObject {
                    put("label", "Start")
                    put("kind", "start")
                })
                add(buildJsonObject {
                    put("label", "End")
                    put("kind", "end")
                })
            })
        }
        "chart" -> buildJsonObject {
            put("chartType", "bar")
            put("labels", buildJsonArray { add(JsonPrimitive("A")); add(JsonPrimitive("B")) })
            put("values", buildJsonArray { add(JsonPrimitive(1)); add(JsonPrimitive(2)) })
        }
        "reading-passage" -> buildJsonObject {
            put("passage", "Passage text.")
        }
        "vocabulary" -> buildJsonObject {
            put("entries", buildJsonArray {
                add(buildJsonObject {
                    put("word", "word")
                    put("definition", "definition")
                })
            })
        }
        "formula" -> buildJsonObject {
            put("latex", "a^2 + b^2 = c^2")
        }
        "mind-map" -> buildJsonObject {
            put("center", "Topic")
            put("branches", buildJsonArray {
                add(buildJsonObject {
                    put("label", "Branch")
                    put("children", buildJsonArray { add(JsonPrimitive("Detail")) })
                })
            })
        }
        "scenario" -> buildJsonObject {
            put("situation", "Situation")
            put("choices", buildJsonArray {
                add(buildJsonObject {
                    put("label", "Best choice")
                    put("outcome", "Outcome")
                    put("verdict", "best")
                })
                add(buildJsonObject {
                    put("label", "Other choice")
                    put("outcome", "Outcome")
                    put("verdict", "poor")
                })
            })
        }
        else -> buildJsonObject { }
    }
    return obj.toPrettyJson()
}

fun contentDataToJson(data: ContentBlockData): JsonObject = when (data) {
    is ContentBlockData.Timeline -> buildJsonObject {
        put("events", buildJsonArray {
            data.events.forEach { event ->
                add(buildJsonObject {
                    put("date", event.date)
                    put("label", event.label)
                    event.detail?.let { put("detail", it) }
                })
            }
        })
    }
    is ContentBlockData.WorkedProblem -> buildJsonObject {
        put("problem", data.problem)
        data.hint?.let { put("hint", it) }
        put("steps", buildJsonArray {
            data.steps.forEach { step ->
                add(buildJsonObject {
                    step.title?.let { put("title", it) }
                    put("body", step.body)
                })
            }
        })
        data.answer?.let { put("answer", it) }
    }
    is ContentBlockData.ComparisonTable -> buildJsonObject {
        put("columns", stringArray(data.columns))
        put("rows", buildJsonArray {
            data.rows.forEach { row ->
                add(buildJsonObject {
                    put("label", row.label)
                    put("cells", stringArray(row.cells))
                })
            }
        })
    }
    is ContentBlockData.Flowchart -> buildJsonObject {
        put("steps", buildJsonArray {
            data.steps.forEach { step ->
                add(buildJsonObject {
                    put("label", step.label)
                    step.kind?.let { put("kind", it) }
                    step.detail?.let { put("detail", it) }
                    step.branch?.let { put("branch", it) }
                })
            }
        })
    }
    is ContentBlockData.Chart -> buildJsonObject {
        put("chartType", data.chartType)
        put("labels", stringArray(data.labels))
        put("values", buildJsonArray { data.values.forEach { add(JsonPrimitive(it)) } })
        data.unit?.let { put("unit", it) }
        if (data.questions.isNotEmpty()) {
            put("questions", buildJsonArray {
                data.questions.forEach { q -> add(choiceQuestionJson(q.question, q.options, q.answer, q.explanation, null, null)) }
            })
        }
    }
    is ContentBlockData.ReadingPassage -> buildJsonObject {
        put("passage", data.passage)
        data.lineOffset?.let { put("lineOffset", it) }
        if (data.questions.isNotEmpty()) {
            put("questions", buildJsonArray {
                data.questions.forEach { q ->
                    add(choiceQuestionJson(q.question, q.options, q.answer, q.explanation, q.lineStart, q.lineEnd))
                }
            })
        }
    }
    is ContentBlockData.Vocabulary -> buildJsonObject {
        put("entries", buildJsonArray {
            data.entries.forEach { entry ->
                add(buildJsonObject {
                    put("word", entry.word)
                    entry.pronunciation?.let { put("pronunciation", it) }
                    put("definition", entry.definition)
                    entry.example?.let { put("example", it) }
                })
            }
        })
    }
    is ContentBlockData.Formula -> buildJsonObject {
        put("latex", data.latex)
        if (data.variables.isNotEmpty()) {
            put("variables", buildJsonArray {
                data.variables.forEach { variable ->
                    add(buildJsonObject {
                        put("symbol", variable.symbol)
                        put("meaning", variable.meaning)
                    })
                }
            })
        }
        data.example?.let { put("example", it) }
    }
    is ContentBlockData.MindMap -> buildJsonObject {
        put("center", data.center)
        put("branches", buildJsonArray {
            data.branches.forEach { branch ->
                add(buildJsonObject {
                    put("label", branch.label)
                    put("children", stringArray(branch.children))
                })
            }
        })
    }
    is ContentBlockData.Scenario -> buildJsonObject {
        put("situation", data.situation)
        put("choices", buildJsonArray {
            data.choices.forEach { choice ->
                add(buildJsonObject {
                    put("label", choice.label)
                    put("outcome", choice.outcome)
                    choice.verdict?.let { put("verdict", it) }
                })
            }
        })
    }
    is ContentBlockData.Unknown ->
        runCatching { Json.parseToJsonElement(data.rawJson) as? JsonObject }
            .getOrNull() ?: buildJsonObject { }
}

private fun choiceQuestionJson(
    question: String,
    options: List<String>,
    answer: String,
    explanation: String?,
    lineStart: Int?,
    lineEnd: Int?,
): JsonObject = buildJsonObject {
    put("question", question)
    put("options", stringArray(options))
    put("answer", answer)
    explanation?.let { put("explanation", it) }
    lineStart?.let { put("lineStart", it) }
    lineEnd?.let { put("lineEnd", it) }
}

private fun stringArray(values: List<String>): JsonArray =
    buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

// ---------------------------------------------------- draft -> authored

private fun MutableMap<String, JsonElement>.putText(key: String, value: String) {
    if (value.isNotBlank()) put(key, JsonPrimitive(value))
}

private fun MutableMap<String, JsonElement>.putList(key: String, values: List<String>) {
    val cleaned = values.map { it.trim() }.filter { it.isNotEmpty() }
    if (cleaned.isNotEmpty()) put(key, stringArray(cleaned))
}

fun QuestionDraft.toAuthoredJson(): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields.putText("id", id)
    fields["type"] = JsonPrimitive(type)
    fields["question"] = JsonPrimitive(question)
    // Canonical answer: structured fields are authoritative.
    val canonical = when (type) {
        "multiple-select" -> JsonArray(
            correctOptions.map { JsonPrimitive(it) },
        ).toString()
        "ordering" -> items.joinToString(" | ")
        "matching" -> pairs.joinToString(" | ") { "${it.left} => ${it.right}" }
        "word-bank" -> blanks.joinToString(" | ")
        "true-false" -> answer.trim().lowercase()
        else -> answer
    }
    fields["answer"] = JsonPrimitive(canonical)
    fields["difficulty"] = JsonPrimitive(difficulty)
    when (type) {
        "multiple-choice", "multiple-select" ->
            fields["options"] = stringArray(options)
        "true-false" ->
            fields["options"] = stringArray(listOf("true", "false"))
    }
    if (type == "multiple-select") {
        fields["correctOptions"] = stringArray(correctOptions)
    }
    if (type == "ordering") fields["items"] = stringArray(items)
    if (type == "matching") {
        fields["pairs"] = buildJsonArray {
            pairs.forEach { pair ->
                add(buildJsonObject {
                    put("left", pair.left)
                    put("right", pair.right)
                })
            }
        }
    }
    if (type == "word-bank") {
        fields["blanks"] = stringArray(blanks)
        fields["wordBank"] = stringArray(wordBank)
    }
    fields.putText("explanation", explanation)
    fields.putText("incorrectExplanation", incorrectExplanation)
    fields.putText("concept", concept)
    fields.putText("hint", hint)
    fields.putList("tags", tags)
    val tutor = LinkedHashMap<String, JsonElement>()
    tutor.putText("simple", tutorSimple)
    // whyCorrect / whyWrong belong only on MC/MS/TF; emitting them
    // elsewhere is a strict-contract error, so they are dropped here
    // (validation warns the author before save).
    if (type in WHY_CORRECT_TYPES) {
        tutor.putText("whyCorrect", tutorWhyCorrect)
        val wrong = tutorWhyWrong.filter { it.option.isNotBlank() && it.why.isNotBlank() }
        if (wrong.isNotEmpty()) {
            tutor["whyWrong"] = buildJsonArray {
                wrong.forEach { entry ->
                    add(buildJsonObject {
                        put("option", entry.option)
                        put("why", entry.why)
                    })
                }
            }
        }
    }
    tutor.putText("mnemonic", tutorMnemonic)
    tutor.putText("example", tutorExample)
    if (tutor.isNotEmpty()) fields["tutor"] = JsonObject(tutor)
    return JsonObject(fields)
}

val WHY_CORRECT_TYPES: Set<String> =
    setOf("multiple-choice", "multiple-select", "true-false")

/**
 * Draft question -> stored model question for `updateDeck`.
 * Structured fields are authoritative and only the fields belonging
 * to the type are carried (the draft keeps stale cross-type values
 * when the author switches type; they must not leak). Tutor
 * whyCorrect/whyWrong only belong on MC/MS/TF. The flat [Question.answer]
 * is re-derived from the structured fields by the model.
 */
fun QuestionDraft.toModel(): Question {
    val questionType = QuestionTypeRegistry.nativeFromWireName(type)
        ?: QuestionType.FLASHCARD
    val tutor = TutorNotes(
        simple = tutorSimple.takeIf { it.isNotBlank() },
        whyCorrect = tutorWhyCorrect.takeIf {
            it.isNotBlank() && type in WHY_CORRECT_TYPES
        },
        mnemonic = tutorMnemonic.takeIf { it.isNotBlank() },
        example = tutorExample.takeIf { it.isNotBlank() },
        whyWrong = if (type in WHY_CORRECT_TYPES) {
            tutorWhyWrong
                .filter { it.option.isNotBlank() && it.why.isNotBlank() }
                .map { WhyWrong(it.option, it.why) }
        } else {
            emptyList()
        },
    ).takeIf {
        it.simple != null || it.whyCorrect != null ||
            it.mnemonic != null || it.example != null ||
            it.whyWrong.isNotEmpty()
    }
    val model = Question(
        id = QuestionId(id),
        type = questionType,
        question = question,
        answer = if (type == "true-false") {
            answer.trim().lowercase()
        } else {
            answer
        },
        difficulty = Difficulty.fromWireName(difficulty) ?: Difficulty.MEDIUM,
        options = when (type) {
            "multiple-choice", "multiple-select" -> options
            "true-false" -> listOf("true", "false")
            else -> emptyList()
        },
        correctOptions = if (type == "multiple-select") {
            correctOptions
        } else {
            emptyList()
        },
        items = if (type == "ordering") items else emptyList(),
        pairs = if (type == "matching") {
            pairs.map { MatchPair(it.left, it.right) }
        } else {
            emptyList()
        },
        blanks = if (type == "word-bank") blanks else emptyList(),
        wordBank = if (type == "word-bank") wordBank else emptyList(),
        explanation = explanation.takeIf { it.isNotBlank() },
        incorrectExplanation = incorrectExplanation.takeIf { it.isNotBlank() },
        concept = concept.takeIf { it.isNotBlank() },
        hint = hint.takeIf { it.isNotBlank() },
        tags = tags.map { it.trim() }.filter { it.isNotEmpty() },
        tutor = tutor,
    )
    // Canonical flat answer for structured types, as on the wire.
    return model.copy(answer = model.canonicalAnswer())
}

/**
 * Deck edit -> repository update. Only editable content crosses;
 * colour/labels/linked modules/favourite/learning path/study state
 * are preserved by `updateDeck` from the stored deck.
 */
fun DeckDraft.toDeckContentUpdate(): DeckContentUpdate = DeckContentUpdate(
    title = title,
    subject = subject.ifBlank { "General" },
    description = description.takeIf { it.isNotBlank() },
    tags = tags.map { it.trim() }.filter { it.isNotEmpty() },
    isSTEM = isSTEM,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    questions = questions.map { it.toModel() },
)

/** Authored JSON for a NEW deck (edits use [toDeckContentUpdate]). */
fun DeckDraft.toAuthoredJson(): String {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["title"] = JsonPrimitive(title)
    fields.putText("subject", subject)
    fields.putText("description", description)
    fields.putList("tags", tags)
    if (isSTEM == true) fields["isSTEM"] = JsonPrimitive(true)
    if (needsEquations == true) fields["needsEquations"] = JsonPrimitive(true)
    if (needsGraphs == true) fields["needsGraphs"] = JsonPrimitive(true)
    fields["questions"] = buildJsonArray {
        questions.forEach { add(it.toAuthoredJson()) }
    }
    return JsonObject(fields).toPrettyJson()
}

fun BlockDraft.toAuthoredJson(): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields.putText("id", id)
    fields["type"] = JsonPrimitive(type)
    when (type) {
        "markdown", "example" -> {
            fields["markdown"] = JsonPrimitive(markdown)
            if (highlightedText.isNotEmpty()) {
                fields["highlightedText"] = stringArray(highlightedText)
            }
            fields.putText("title", title)
        }
        "callout" -> {
            fields["markdown"] = JsonPrimitive(markdown)
            if (highlightedText.isNotEmpty()) {
                fields["highlightedText"] = stringArray(highlightedText)
            }
            fields.putText("title", title)
            fields.putText("tone", tone)
        }
        "image" -> {
            fields["url"] = JsonPrimitive(url)
            fields["alt"] = JsonPrimitive(alt)
            fields.putText("caption", caption)
            fields.putText("title", title)
        }
        "checkpoint" -> fields["questionId"] = JsonPrimitive(questionId)
        "divider" -> Unit
        "activity" -> {
            fields.putText("deckId", deckId)
            fields.putText("markdown", markdown)
            fields.putText("title", title)
        }
        else -> {
            // Structured types emit from the typed form model
            // (legacy JSON payloads parse into it first). Unknown
            // future types preserve their payload verbatim; import
            // validation is the judge for those.
            val structured = effectiveContent()
            if (structured != null) {
                fields["content"] = structured.toContentJson(type)
            } else {
                val preserved = runCatching {
                    Json.parseToJsonElement(contentJson) as? JsonObject
                }.getOrNull()
                if (preserved != null) fields["content"] = preserved
            }
            fields.putText("title", title)
            fields.putText("markdown", markdown)
            if (highlightedText.isNotEmpty() && markdown.isNotBlank()) {
                fields["highlightedText"] = stringArray(highlightedText)
            }
        }
    }
    return JsonObject(fields)
}

private fun blocksJson(blocks: List<BlockDraft>): JsonArray =
    buildJsonArray { blocks.forEach { add(it.toAuthoredJson()) } }

private fun questionsJson(questions: List<QuestionDraft>): JsonArray =
    buildJsonArray { questions.forEach { add(it.toAuthoredJson()) } }

/**
 * Authored pool: nine-type questions plus exam-grade questions
 * verbatim, so checkpoint blocks referencing exam-grade ids
 * resolve at import and the pool round-trips through the
 * preserved side channel.
 */
private fun questionsJson(
    questions: List<QuestionDraft>,
    examQuestions: List<ExamQuestionDraft>,
): JsonArray = buildJsonArray {
    questions.forEach { add(it.toAuthoredJson()) }
    examQuestions.forEach { exam ->
        val raw = runCatching {
            Json.parseToJsonElement(exam.toRawJson()) as? JsonObject
        }.getOrNull()
        if (raw != null) add(raw)
    }
}

fun ModuleDraft.toAuthoredJson(nowMs: Long): String {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["id"] = JsonPrimitive(id)
    fields["title"] = JsonPrimitive(title)
    fields.putText("subject", subject)
    fields.putText("description", description)
    fields["difficulty"] = JsonPrimitive(difficulty)
    fields.putText("emoji", emoji)
    fields.putText("color", color)
    fields.putList("tags", tags)
    fields["isSTEM"] = JsonPrimitive(isSTEM)
    fields["needsEquations"] = JsonPrimitive(needsEquations)
    fields["needsGraphs"] = JsonPrimitive(needsGraphs)
    fields.putList("objectives", objectives)
    estimatedMinutes.trim().toDoubleOrNull()?.let {
        fields["estimatedMinutes"] = JsonPrimitive(it)
    }
    fields["blocks"] = blocksJson(blocks)
    if (questions.isNotEmpty() || examQuestions.isNotEmpty()) {
        fields["questions"] = questionsJson(questions, examQuestions)
    }
    fields.putList("linkedDeckIds", linkedDeckIds)
    fields.putList("labelIds", labelIds)
    if (favorite) fields["favorite"] = JsonPrimitive(true)
    if (archived) fields["archived"] = JsonPrimitive(true)
    createdAtMs?.let { fields["createdAt"] = JsonPrimitive(it) }
    fields["updatedAt"] = JsonPrimitive(nowMs)
    notes?.let { fields.putText("notes", it) }
    notebookId?.let { fields.putText("notebookId", it) }
    return JsonObject(fields).toPrettyJson()
}

private fun AssessmentDraft.toAuthoredJson(): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields.putText("id", id)
    fields.putText("title", title)
    passingScore.trim().toDoubleOrNull()?.let {
        fields["passingScore"] = JsonPrimitive(it)
    }
    timeLimitMinutes.trim().toDoubleOrNull()?.let {
        fields["timeLimitMinutes"] = JsonPrimitive(it)
    }
    if (questions.isNotEmpty() || examQuestions.isNotEmpty()) {
        fields["questions"] = questionsJson(questions, examQuestions)
    }
    return JsonObject(fields)
}

fun CourseDraft.toAuthoredJson(nowMs: Long): String {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["id"] = JsonPrimitive(id)
    fields["title"] = JsonPrimitive(title)
    fields.putText("subject", subject)
    fields.putText("description", description)
    fields.putText("level", level)
    fields.putText("emoji", emoji)
    fields.putText("color", color)
    fields.putList("tags", tags)
    fields["isSTEM"] = JsonPrimitive(isSTEM)
    fields["needsEquations"] = JsonPrimitive(needsEquations)
    fields["needsGraphs"] = JsonPrimitive(needsGraphs)
    fields.putList("objectives", objectives)
    estimatedMinutes.trim().toDoubleOrNull()?.let {
        fields["estimatedMinutes"] = JsonPrimitive(it)
    }
    if (sources.isNotEmpty()) {
        fields["sources"] = buildJsonArray {
            sources.forEach { source ->
                add(buildJsonObject {
                    put("id", source.id)
                    put("title", source.title.ifBlank { "Reference" })
                    if (source.content.isNotBlank()) put("content", source.content)
                })
            }
        }
    }
    fields["modules"] = buildJsonArray {
        modules.forEach { module ->
            add(buildJsonObject {
                put("id", module.id)
                put("title", module.title)
                if (module.summary.isNotBlank()) put("summary", module.summary)
                val objectives = module.objectives.filter { it.isNotBlank() }
                if (objectives.isNotEmpty()) put("objectives", stringArray(objectives))
                put("lessons", buildJsonArray {
                    module.lessons.forEach { lesson ->
                        add(buildJsonObject {
                            put("id", lesson.id)
                            put("title", lesson.title)
                            if (lesson.summary.isNotBlank()) {
                                put("summary", lesson.summary)
                            }
                            val lessonObjectives =
                                lesson.objectives.filter { it.isNotBlank() }
                            if (lessonObjectives.isNotEmpty()) {
                                put("objectives", stringArray(lessonObjectives))
                            }
                            lesson.estimatedMinutes.trim().toDoubleOrNull()?.let {
                                put("estimatedMinutes", it)
                            }
                            put("blocks", blocksJson(lesson.blocks))
                            if (lesson.questions.isNotEmpty() ||
                                lesson.examQuestions.isNotEmpty()
                            ) {
                                put(
                                    "questions",
                                    questionsJson(
                                        lesson.questions,
                                        lesson.examQuestions,
                                    ),
                                )
                            }
                            val linked = lesson.linkedDeckIds.filter { it.isNotBlank() }
                            if (linked.isNotEmpty()) {
                                put("linkedDeckIds", stringArray(linked))
                            }
                        })
                    }
                })
                module.quiz?.let { put("quiz", it.toAuthoredJson()) }
                val linked = module.linkedDeckIds.filter { it.isNotBlank() }
                if (linked.isNotEmpty()) put("linkedDeckIds", stringArray(linked))
            })
        }
    }
    finalExam?.let { fields["finalExam"] = it.toAuthoredJson() }
    fields.putList("linkedDeckIds", linkedDeckIds)
    fields.putList("labelIds", labelIds)
    if (favorite) fields["favorite"] = JsonPrimitive(true)
    if (archived) fields["archived"] = JsonPrimitive(true)
    createdAtMs?.let { fields["createdAt"] = JsonPrimitive(it) }
    fields["updatedAt"] = JsonPrimitive(nowMs)
    return JsonObject(fields).toPrettyJson()
}

fun CheatSheetDraft.toAuthoredJson(nowMs: Long): String {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["id"] = JsonPrimitive(id)
    fields["title"] = JsonPrimitive(title)
    fields.putText("subject", subject)
    fields.putText("color", color)
    fields["sections"] = buildJsonArray {
        sections.forEach { section ->
            add(buildJsonObject {
                put("id", section.id)
                put("title", section.title)
                put("points", buildJsonArray {
                    section.points.forEach { point ->
                        add(buildJsonObject {
                            put("id", point.id)
                            put("text", point.text)
                        })
                    }
                })
            })
        }
    }
    createdAtMs?.let { fields["createdAt"] = JsonPrimitive(it) }
    fields["updatedAt"] = JsonPrimitive(nowMs)
    return JsonObject(fields).toPrettyJson()
}

/** Suggested file name for the import pipeline / export. */
fun authoredFileName(kind: ArtifactKind, title: String): String {
    val slug = title.lowercase()
        .map { ch -> if (ch.isLetterOrDigit()) ch else '-' }
        .joinToString("")
        .replace(Regex("-+"), "-")
        .trim('-')
        .take(48)
        .trim('-')
        .ifBlank { "untitled" }
    val prefix = when (kind) {
        ArtifactKind.DECK -> "deck"
        ArtifactKind.MODULE -> "module"
        ArtifactKind.COURSE -> "course"
        ArtifactKind.CHEAT_SHEET -> "cheat-sheet"
        ArtifactKind.EXAM -> "exam"
    }
    return "$prefix-$slug.json"
}


// ------------------------------------------------- exam-grade editor

/**
 * The 20 exam-grade type wires, in registry order — derived
 * from the registry capability flags so the pool editor can
 * never drift from the types the registry says it supports.
 */
val EXAM_GRADE_TYPE_WIRES: List<String> =
    QuestionTypeRegistry
        .typesFor(QuestionSurface.EXAM_GRADE_POOL_EDITOR)
        .map { it.wireName }

fun PreservedExamQuestion.toDraft(): ExamQuestionDraft =
    question.toExamDraft(rawJson = rawJson)

/**
 * Verbatim question JSON with the edited fields overlaid. Blank
 * optional fields are removed (never emitted as null/"").
 *
 * A loaded/authored payload ([ExamQuestionDraft.payloadLoaded])
 * overlays every structured field — marks, items, pairs, blanks,
 * word bank, stimulus table/chart, numeric, rubric, parts,
 * assertion/reason, diagram, grid, checklist, tier 2, tutor —
 * and the canonical answer is re-derived from it, so payload
 * edits actually reach storage. Unknown future fields in
 * [ExamQuestionDraft.rawJson] survive untouched. A recovered
 * pre-payload draft overlays only the common fields it could
 * see, so it can never blank structure it never loaded; options
 * then only overlay when the draft carries them.
 */
fun ExamQuestionDraft.toRawJson(): String {
    val base = rawJson.takeIf { it.isNotBlank() }?.let {
        runCatching { Json.parseToJsonElement(it) as? JsonObject }
            .getOrNull()
    } ?: JsonObject(emptyMap())
    val fields = LinkedHashMap<String, JsonElement>(base)
    fields["id"] = JsonPrimitive(id)
    fields["type"] = JsonPrimitive(type)
    fields["question"] = JsonPrimitive(question)
    fields["difficulty"] = JsonPrimitive(difficulty)
    fun overlayText(key: String, value: String) {
        if (value.isBlank()) fields.remove(key)
        else fields[key] = JsonPrimitive(value.trim())
    }
    fun overlayList(key: String, values: List<String>) {
        val clean = values.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) fields.remove(key)
        else fields[key] = JsonArray(clean.map { JsonPrimitive(it) })
    }
    overlayText("explanation", explanation)
    overlayText("concept", concept)
    overlayText("hint", hint)
    overlayText("stimulus", stimulus)
    if (!payloadLoaded) {
        fields["answer"] = JsonPrimitive(answer)
        if (options.isNotEmpty()) {
            fields["options"] =
                JsonArray(options.map { JsonPrimitive(it) })
        }
        if (correctOptions.isNotEmpty()) {
            fields["correctOptions"] =
                JsonArray(correctOptions.map { JsonPrimitive(it) })
        }
        return JsonObject(fields).toString()
    }

    val domain = toExamQuestion()
    fields["answer"] = JsonPrimitive(domain.answer)
    overlayText("incorrectExplanation", incorrectExplanation)
    overlayList("options", options)
    overlayList("correctOptions", correctOptions)
    overlayList("items", items)
    overlayList("blanks", blanks)
    overlayList("wordBank", wordBank)
    overlayList("tags", tags)
    overlayText("assertion", assertion)
    overlayText("reason", reason)
    overlayText("diagram", diagram)
    fields["points"] = JsonPrimitive(domain.points)
    if (domain.pairs.isEmpty()) {
        fields.remove("pairs")
    } else {
        fields["pairs"] = JsonArray(domain.pairs.map { pair ->
            buildJsonObject {
                put("left", pair.left)
                put("right", pair.right)
            }
        })
    }
    val table = domain.stimulusTable
    if (table == null) {
        fields.remove("stimulusTable")
    } else {
        fields["stimulusTable"] = buildJsonObject {
            put(
                "columns",
                JsonArray(table.columns.map { JsonPrimitive(it) }),
            )
            put(
                "rows",
                JsonArray(table.rows.map { row ->
                    JsonArray(row.map { JsonPrimitive(it) })
                }),
            )
        }
    }
    val chart = domain.stimulusChart
    if (chart == null) {
        fields.remove("stimulusChart")
    } else {
        fields["stimulusChart"] = buildJsonObject {
            put("chartType", chart.chartType.wireName)
            put(
                "labels",
                JsonArray(chart.labels.map { JsonPrimitive(it) }),
            )
            put(
                "values",
                JsonArray(chart.values.map { JsonPrimitive(it) }),
            )
            chart.unit?.let { put("unit", it) }
        }
    }
    val numeric = domain.numeric
    if (numeric == null) {
        fields.remove("numeric")
    } else {
        fields["numeric"] = buildJsonObject {
            put("value", numeric.value)
            numeric.tolerance?.let { put("tolerance", it) }
            numeric.unit?.let { put("unit", it) }
        }
    }
    if (domain.rubric.isEmpty()) {
        fields.remove("rubric")
    } else {
        fields["rubric"] = JsonArray(domain.rubric.map { entry ->
            buildJsonObject {
                put("criterion", entry.criterion)
                put("points", entry.points)
            }
        })
    }
    if (domain.parts.isEmpty()) {
        fields.remove("parts")
    } else {
        fields["parts"] = JsonArray(domain.parts.map { part ->
            buildJsonObject {
                put("id", part.id)
                put("label", part.label)
                put("question", part.question)
                put("answer", part.answer)
                if (part.options.isNotEmpty()) {
                    put(
                        "options",
                        JsonArray(
                            part.options.map { JsonPrimitive(it) },
                        ),
                    )
                }
                part.points?.let { put("points", it) }
            }
        })
    }
    val grid = domain.grid
    if (grid == null) {
        fields.remove("grid")
    } else {
        fields["grid"] = buildJsonObject {
            put(
                "rows",
                JsonArray(grid.rows.map { JsonPrimitive(it) }),
            )
            put(
                "columns",
                JsonArray(grid.columns.map { JsonPrimitive(it) }),
            )
            put(
                "correct",
                JsonArray(grid.correct.map { JsonPrimitive(it) }),
            )
        }
    }
    if (domain.checklist.isEmpty()) {
        fields.remove("checklist")
    } else {
        fields["checklist"] = JsonArray(domain.checklist.map { entry ->
            buildJsonObject {
                put("step", entry.step)
                put("points", entry.points)
            }
        })
    }
    val tier2 = domain.tier2
    if (tier2 == null) {
        fields.remove("tier2")
    } else {
        fields["tier2"] = buildJsonObject {
            put("question", tier2.question)
            put(
                "options",
                JsonArray(tier2.options.map { JsonPrimitive(it) }),
            )
            put("answer", tier2.answer)
        }
    }
    val tutor = domain.tutor
    if (tutor == null) {
        fields.remove("tutor")
    } else {
        fields["tutor"] = buildJsonObject {
            tutor.simple?.let { put("simple", it) }
            tutor.whyCorrect?.let { put("whyCorrect", it) }
            tutor.mnemonic?.let { put("mnemonic", it) }
            tutor.example?.let { put("example", it) }
            if (tutor.whyWrong.isNotEmpty()) {
                put(
                    "whyWrong",
                    JsonArray(tutor.whyWrong.map { entry ->
                        buildJsonObject {
                            put("option", entry.option)
                            put("why", entry.why)
                        }
                    }),
                )
            }
        }
    }
    return JsonObject(fields).toString()
}
