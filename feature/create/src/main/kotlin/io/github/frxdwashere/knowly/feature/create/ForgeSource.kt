package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.StudyModule

/**
 * Prompt Forge source picker (#98): existing library content the
 * learner can ground a Forge prompt in, instead of only pasted text.
 *
 * A [ForgeSourceOption] is the lightweight picker row (summaries only,
 * no content load); a [ForgeSourceMaterial] is the extracted plain
 * text actually embedded in the prompt, loaded on demand when the
 * prompt is built. Extraction is deliberately text-only: image/data
 * URLs and unknown structured payloads never enter the prompt, and
 * each source is capped so a whole course cannot produce an
 * unbounded prompt (truncation is disclosed inside the material).
 */

enum class ForgeSourceKind(val promptLabel: String) {
    DECK("deck"),
    MODULE("module"),
    COURSE("course"),
    CHEAT_SHEET("cheat sheet"),
    NOTEBOOK("notebook"),
}

data class ForgeSourceOption(
    val kind: ForgeSourceKind,
    val id: String,
    val title: String,
    val subject: String = "",
    /** Picker count (questions/blocks/lessons/points/pages by kind);
     * the UI localizes the unit. Counts only, never content. */
    val itemCount: Int = 0,
) {
    /** Stable selection key; ids are only unique within a kind. */
    val key: String get() = "${kind.name}:$id"
}

data class ForgeSourceMaterial(
    val kind: ForgeSourceKind,
    val title: String,
    val subject: String = "",
    val text: String,
    val truncated: Boolean = false,
)

/**
 * Notebook sources live outside the repository (file-backed feature),
 * so the composition root supplies them through this port. Returning
 * an empty list / null is honest "no notebooks", never a fake row.
 */
interface ForgeNotebookSources {
    suspend fun options(): List<ForgeSourceOption>
    suspend fun load(option: ForgeSourceOption): ForgeSourceMaterial?
}

object ForgeSourceLimits {
    /** Bounds prompt size and keeps the picker decision meaningful. */
    const val MAX_SELECTED: Int = 5

    /** Per-source character cap (~10k tokens worst case per source). */
    const val MAX_CHARS_PER_SOURCE: Int = 40_000
}

/** Cap + disclose. Cut on a line boundary when one is nearby. */
internal fun cappedMaterial(
    kind: ForgeSourceKind,
    title: String,
    subject: String,
    rawText: String,
): ForgeSourceMaterial {
    val text = rawText.trim()
    if (text.length <= ForgeSourceLimits.MAX_CHARS_PER_SOURCE) {
        return ForgeSourceMaterial(kind, title, subject, text)
    }
    val hard = text.substring(0, ForgeSourceLimits.MAX_CHARS_PER_SOURCE)
    val cut = hard.lastIndexOf('\n').takeIf { it > hard.length / 2 } ?: hard.length
    return ForgeSourceMaterial(
        kind = kind,
        title = title,
        subject = subject,
        text = hard.substring(0, cut).trimEnd() +
            "\n\n[Source truncated here to keep the prompt usable; " +
            "build only from the material above.]",
        truncated = true,
    )
}

fun Deck.toForgeMaterial(): ForgeSourceMaterial {
    val out = StringBuilder()
    out.appendLine("Deck: $title")
    if (subject.isNotBlank()) out.appendLine("Subject: $subject")
    description?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
    if (tags.isNotEmpty()) out.appendLine("Tags: ${tags.joinToString(", ")}")
    out.appendLine()
    questions.forEachIndexed { index, question ->
        out.appendLine(questionText(index + 1, question))
        out.appendLine()
    }
    return cappedMaterial(ForgeSourceKind.DECK, title, subject, out.toString())
}

fun StudyModule.toForgeMaterial(): ForgeSourceMaterial {
    val out = StringBuilder()
    out.appendLine("Module: $title")
    if (subject.isNotBlank()) out.appendLine("Subject: $subject")
    description?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
    appendObjectives(out, objectives)
    out.appendLine()
    blocks.forEach { block -> appendBlock(out, block, questions) }
    return cappedMaterial(ForgeSourceKind.MODULE, title, subject, out.toString())
}

fun Course.toForgeMaterial(): ForgeSourceMaterial {
    val out = StringBuilder()
    out.appendLine("Course: $title")
    if (subject.isNotBlank()) out.appendLine("Subject: $subject")
    level?.takeIf { it.isNotBlank() }?.let { out.appendLine("Level: $it") }
    description?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
    appendObjectives(out, objectives)
    sources.filter { it.content.isNotBlank() }.forEach { source ->
        out.appendLine()
        out.appendLine("Reference: ${source.title}")
        out.appendLine(source.content.trim())
    }
    modules.forEach { module ->
        out.appendLine()
        out.appendLine("# Module: ${module.title}")
        module.summary?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
        appendObjectives(out, module.objectives)
        module.lessons.forEach { lesson -> appendLesson(out, lesson) }
        module.quiz?.let { quiz ->
            out.appendLine()
            out.appendLine("## ${quiz.title}")
            quiz.questions.forEachIndexed { index, question ->
                out.appendLine(questionText(index + 1, question))
                out.appendLine()
            }
        }
    }
    finalExam?.let { exam ->
        out.appendLine()
        out.appendLine("# ${exam.title}")
        exam.questions.forEachIndexed { index, question ->
            out.appendLine(questionText(index + 1, question))
            out.appendLine()
        }
    }
    return cappedMaterial(ForgeSourceKind.COURSE, title, subject, out.toString())
}

fun CheatSheet.toForgeMaterial(): ForgeSourceMaterial {
    val out = StringBuilder()
    out.appendLine("Cheat sheet: $title")
    if (subject.isNotBlank()) out.appendLine("Subject: $subject")
    sections.forEach { section ->
        out.appendLine()
        out.appendLine("## ${section.title}")
        section.points.forEach { point -> out.appendLine("- ${point.text}") }
    }
    return cappedMaterial(
        ForgeSourceKind.CHEAT_SHEET, title, subject, out.toString(),
    )
}

/**
 * Notebook material from already-extracted page text (the notebooks
 * feature owns page/element shapes; the composition root maps them
 * with its `textFromPage`). Ink-only pages contribute nothing and are
 * disclosed by count rather than silently dropped.
 */
fun forgeNotebookMaterial(
    title: String,
    subject: String,
    pageTexts: List<String>,
): ForgeSourceMaterial {
    val out = StringBuilder()
    out.appendLine("Notebook: $title")
    if (subject.isNotBlank()) out.appendLine("Subject: $subject")
    var inkOnly = 0
    pageTexts.forEachIndexed { index, text ->
        if (text.isBlank()) {
            inkOnly++
        } else {
            out.appendLine()
            out.appendLine("## Page ${index + 1}")
            out.appendLine(text.trim())
        }
    }
    if (inkOnly > 0) {
        out.appendLine()
        out.appendLine(
            "[$inkOnly page(s) contain only handwriting/images with no " +
                "extractable text and are not included.]",
        )
    }
    return cappedMaterial(ForgeSourceKind.NOTEBOOK, title, subject, out.toString())
}

private fun appendObjectives(out: StringBuilder, objectives: List<String>) {
    val clean = objectives.filter { it.isNotBlank() }
    if (clean.isEmpty()) return
    out.appendLine("Objectives:")
    clean.forEach { out.appendLine("- $it") }
}

private fun appendLesson(out: StringBuilder, lesson: Lesson) {
    out.appendLine()
    out.appendLine("## Lesson: ${lesson.title}")
    lesson.summary?.takeIf { it.isNotBlank() }?.let { out.appendLine(it) }
    appendObjectives(out, lesson.objectives)
    lesson.blocks.forEach { block -> appendBlock(out, block, lesson.questions) }
}

private fun appendBlock(
    out: StringBuilder,
    block: ContentBlock,
    questionPool: List<Question>,
) {
    block.title?.takeIf { it.isNotBlank() }?.let { out.appendLine("### $it") }
    block.markdown?.takeIf { it.isNotBlank() }?.let { out.appendLine(it.trim()) }
    // Checkpoint blocks teach through their question; resolve it so
    // the source carries the checked concept, not just an id.
    block.questionId?.let { qid ->
        questionPool.firstOrNull { it.id == qid }?.let { question ->
            out.appendLine("Checkpoint: ${question.question}")
            out.appendLine("Answer: ${question.answer}")
            question.explanation?.takeIf { it.isNotBlank() }
                ?.let { out.appendLine("Explanation: $it") }
        }
    }
    // Images: alt/caption only. URLs (often data: blobs) never enter.
    listOfNotNull(block.alt, block.caption)
        .filter { it.isNotBlank() }
        .forEach { out.appendLine("[Image: $it]") }
    when (val data = block.data) {
        is ContentBlockData.Timeline -> data.events.forEach { event ->
            out.appendLine(
                "- ${event.date}: ${event.label}" +
                    (event.detail?.takeIf { it.isNotBlank() }
                        ?.let { " — $it" } ?: ""),
            )
        }
        is ContentBlockData.WorkedProblem -> {
            out.appendLine("Problem: ${data.problem}")
            data.steps.forEach { step ->
                out.appendLine(
                    "- " + (step.title?.takeIf { it.isNotBlank() }
                        ?.let { "$it: " } ?: "") + step.body,
                )
            }
            data.answer?.takeIf { it.isNotBlank() }
                ?.let { out.appendLine("Answer: $it") }
        }
        is ContentBlockData.ComparisonTable -> {
            if (data.columns.isNotEmpty()) {
                out.appendLine(data.columns.joinToString(" | "))
            }
            data.rows.forEach { row ->
                out.appendLine(
                    (listOf(row.label) + row.cells).joinToString(" | "),
                )
            }
        }
        is ContentBlockData.Flowchart -> data.steps.forEach { step ->
            out.appendLine(
                "- ${step.label}" +
                    (step.detail?.takeIf { it.isNotBlank() }
                        ?.let { ": $it" } ?: "") +
                    (step.branch?.takeIf { it.isNotBlank() }
                        ?.let { " ($it)" } ?: ""),
            )
        }
        is ContentBlockData.Chart -> {
            out.appendLine(
                "Chart (${data.chartType}): " +
                    data.labels.zip(data.values)
                        .joinToString(", ") { (label, value) -> "$label=$value" },
            )
            data.questions.forEach { q ->
                out.appendLine("Check: ${q.question} Answer: ${q.answer}")
            }
        }
        is ContentBlockData.ReadingPassage -> {
            out.appendLine(data.passage.trim())
            data.questions.forEach { q ->
                out.appendLine("Check: ${q.question} Answer: ${q.answer}")
            }
        }
        is ContentBlockData.Vocabulary -> data.entries.forEach { entry ->
            out.appendLine(
                "- ${entry.word}: ${entry.definition}" +
                    (entry.example?.takeIf { it.isNotBlank() }
                        ?.let { " (e.g. $it)" } ?: ""),
            )
        }
        is ContentBlockData.Formula -> {
            out.appendLine("Formula: ${data.latex}")
            data.variables.forEach { variable ->
                out.appendLine("- ${variable.symbol}: ${variable.meaning}")
            }
            data.example?.takeIf { it.isNotBlank() }
                ?.let { out.appendLine("Example: $it") }
        }
        is ContentBlockData.MindMap -> {
            out.appendLine("Center: ${data.center}")
            data.branches.forEach { branch ->
                out.appendLine(
                    "- ${branch.label}" +
                        if (branch.children.isEmpty()) {
                            ""
                        } else {
                            ": ${branch.children.joinToString(", ")}"
                        },
                )
            }
        }
        is ContentBlockData.Scenario -> {
            out.appendLine("Scenario: ${data.situation}")
            data.choices.forEach { choice ->
                out.appendLine("- ${choice.label} -> ${choice.outcome}")
            }
        }
        // Unknown/future payloads and plain blocks: markdown above is
        // all we can honestly carry; raw JSON stays out of the prompt.
        is ContentBlockData.Unknown, null -> Unit
    }
    out.appendLine()
}

private fun questionText(number: Int, question: Question): String {
    val out = StringBuilder()
    out.appendLine("$number. [${question.type.wireName}] ${question.question}")
    if (question.options.isNotEmpty()) {
        out.appendLine("Options: ${question.options.joinToString(" | ")}")
    }
    if (question.items.isNotEmpty()) {
        out.appendLine("Items: ${question.items.joinToString(" | ")}")
    }
    if (question.pairs.isNotEmpty()) {
        out.appendLine(
            "Pairs: " +
                question.pairs.joinToString(" | ") { "${it.left} => ${it.right}" },
        )
    }
    if (question.wordBank.isNotEmpty()) {
        out.appendLine("Word bank: ${question.wordBank.joinToString(" | ")}")
    }
    out.appendLine("Answer: ${question.answer}")
    question.concept?.takeIf { it.isNotBlank() }
        ?.let { out.appendLine("Concept: $it") }
    question.explanation?.takeIf { it.isNotBlank() }
        ?.let { out.appendLine("Explanation: $it") }
    question.tutor?.whyCorrect?.takeIf { it.isNotBlank() }
        ?.let { out.appendLine("Why correct: $it") }
    return out.toString().trimEnd()
}
