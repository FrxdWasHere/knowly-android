package io.github.frxdwashere.knowly.feature.print.builders

import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.mergeAuthoredPool
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.ExamHeader
import io.github.frxdwashere.knowly.feature.print.model.PaperBreaks
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintText
import io.github.frxdwashere.knowly.feature.print.model.PrintTextRun
import io.github.frxdwashere.knowly.feature.print.model.joinPrintText
import kotlin.random.Random

/**
 * One preserved exam-grade question handed to print, with the
 * authored [position] it held in its full pool (native +
 * exam-grade interleaved) when the import path knew it. Null
 * position = legacy pool whose interleaving was already split
 * upstream; those print after the native items, as before.
 * [container] / [containerId] name the owning pool
 * (`deck` | `lesson` | `module` | `assessment` + owner id) and
 * scope course print, where one list carries every lesson and
 * assessment pool; deck / exam / module callers fetch one
 * container already and may leave them null. Print-local mirror
 * of the data layer's preserved entry: `:feature:print` does not
 * depend on `:data:library`, so the route maps entries across.
 */
data class PreservedPrintQuestion(
    val question: ExamQuestion,
    val position: Int? = null,
    val container: String? = null,
    val containerId: String? = null,
)

/**
 * Builders turning library content into [PrintDocument]s for decks,
 * modules, courses, cheat sheets and exams. Pure functions over core
 * models; the same document feeds preview pagination, PDF, DOCX and the
 * system print adapter, so what is previewed is what prints.
 */
object PrintDocumentBuilders {

    // ------------------------------------------------------------ deck

    /** One printable deck item: a native card or a preserved
     * exam-grade question from the side-channel pool. */
    private sealed interface DeckPrintItem {
        data class Native(val question: Question) : DeckPrintItem
        data class ExamGrade(
            val question: ExamQuestion,
            val position: Int? = null,
        ) : DeckPrintItem
    }

    /**
     * Interleave preserved items into a native pool at their
     * authored positions via the one shared authored-pool merge
     * ([mergeAuthoredPool], the same merge deck-wire export
     * delegates to), so print order matches exported order —
     * including duplicate authored positions, which keep pool
     * order. [native] carries null placeholders for native items
     * a filter dropped (suspended, subset/type filters), so an
     * authored position still counts them and the surviving
     * items keep their authored relative order. Positioned
     * items land at their authored index (clamped, never
     * thrown on); unpositioned legacy items append in pool
     * order after everything else.
     */
    private fun <T> interleaveAuthored(
        native: List<T?>,
        preserved: List<Pair<Int?, T>>,
    ): List<T> = mergeAuthoredPool(native, preserved)

    /**
     * The deck's preserved exam-grade pool as print items.
     * Suspended questions never print, and an id already carried
     * by a native card (or an earlier pool entry) is not printed
     * twice.
     */
    private fun examGradeItems(
        deck: Deck,
        entries: List<PreservedPrintQuestion>,
    ): List<DeckPrintItem.ExamGrade> {
        val seen = deck.questions.mapTo(mutableSetOf()) { it.id.value }
        return entries.mapNotNull { entry ->
            val question = entry.question
            if (QuestionId(question.id) in deck.suspended ||
                !seen.add(question.id)
            ) {
                null
            } else {
                DeckPrintItem.ExamGrade(question, entry.position)
            }
        }
    }

    /**
     * One deck print pool in authored order: the surviving
     * native cards (null placeholders in [deck] order for the
     * ones a filter dropped) interleaved with [examItems] at
     * their authored positions.
     */
    private fun deckItems(
        deck: Deck,
        survivingNative: List<Question>,
        examItems: List<DeckPrintItem.ExamGrade>,
    ): List<DeckPrintItem> {
        val survivingIds = survivingNative.mapTo(mutableSetOf()) { it.id }
        return interleaveAuthored(
            native = deck.questions.map { question ->
                if (question.id in survivingIds) {
                    DeckPrintItem.Native(question)
                } else {
                    null
                }
            },
            preserved = examItems.map { it.position to it },
        )
    }

    /**
     * Deck document. [mode] defaults to the persisted
     * [PrintOptions.deckPrintMode]. Flashcard mode applies the
     * subset + type filters first, then the #113 selection
     * (all / random N under the persisted seed / range N..N), so
     * preview, PDF, DOCX and system print all print the exact set
     * the studio shows. [examGradeEntries] is the deck's preserved
     * exam-grade questions (the 20 types the nine-type deck model
     * cannot hold): they print in both modes, interleaved at
     * their authored positions (legacy unpositioned entries
     * append after the native cards), and count in the subtitle
     * and the flashcard pool, so no surface undercounts the
     * deck. Numbering and the answer key follow the interleaved
     * order; flashcard range selection counts into it too.
     * [nowMs] is injectable for due-pool tests.
     */
    fun deck(
        deck: Deck,
        options: PrintOptions,
        mode: DeckPrintMode? = null,
        shuffleSeed: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
        examGradeEntries: List<PreservedPrintQuestion> = emptyList(),
    ): PrintDocument {
        val resolvedMode = mode ?: options.deckPrintMode
        val blocks = mutableListOf<PrintBlock>()
        deck.description?.takeIf { it.isNotBlank() }?.let {
            blocks += PrintBlock.Paragraph(richMarkdown(it))
        }
        var poolSize: Int? = null
        val printedCount: Int
        when (resolvedMode) {
            DeckPrintMode.FLASHCARDS -> {
                // Subset/type filters first, then the same
                // suspended/duplicate guard as questions mode;
                // the filtered pool keeps authored order, so
                // range selection counts authored positions.
                val pool: List<DeckPrintItem> = deckItems(
                    deck,
                    FlashcardSelection.pool(deck, options, nowMs),
                    examGradeItems(
                        deck,
                        FlashcardSelection.examPool(
                            deck, examGradeEntries, options, nowMs,
                        ),
                    ),
                )
                poolSize = pool.size
                val selected = FlashcardSelection.select(pool, options)
                printedCount = selected.size
                if (selected.isEmpty()) {
                    // Never a blank/refused document (#112): say why.
                    blocks += PrintBlock.Paragraph(
                        "No cards match the current flashcard filters.",
                        italic = true,
                    )
                }
                // At 6+ cards per page the backs are answer-only
                // (#116) in preview, PDF, DOCX and system print
                // alike, because the block itself carries no
                // explanation to leak into any of them.
                val omitExplanation = options.flashcardBacksAnswerOnly()
                selected.forEach { item ->
                    blocks += when (item) {
                        is DeckPrintItem.Native -> PrintBlock.Flashcard(
                            front = flashcardFront(item.question),
                            back = flashcardBack(
                                item.question, omitExplanation,
                            ),
                            promptImages = markdownImages(
                                item.question.question,
                            ),
                            frontImages = flashcardFrontImages(
                                item.question,
                            ),
                            backImages = flashcardBackImages(
                                item.question, omitExplanation,
                            ),
                        )
                        is DeckPrintItem.ExamGrade -> examFlashcard(
                            item.question, omitExplanation,
                        )
                    }
                }
            }
            DeckPrintMode.QUESTIONS -> {
                val items: List<DeckPrintItem> = deckItems(
                    deck,
                    deck.activeQuestions,
                    examGradeItems(deck, examGradeEntries),
                )
                val ordered = if (shuffleSeed != null) {
                    items.shuffled(Random(shuffleSeed))
                } else {
                    items
                }
                printedCount = ordered.size
                ordered.forEachIndexed { index, item ->
                    blocks += deckItemBlocks(index + 1, item, options)
                }
                if (options.includeAnswerKey && ordered.isNotEmpty()) {
                    blocks += PrintBlock.PageBreak
                    blocks += PrintBlock.Heading(1, "Answer key")
                    ordered.forEachIndexed { index, item ->
                        blocks += deckItemAnswerKey(index + 1, item)
                    }
                }
            }
        }
        val unit = if (resolvedMode == DeckPrintMode.FLASHCARDS) {
            "flashcards"
        } else {
            "questions"
        }
        return PrintDocument(
            title = deck.title,
            subtitle = "${deck.subject} · $printedCount $unit",
            subject = deck.subject,
            kind = PrintDocumentKind.DECK,
            blocks = blocks,
            themeId = options.docThemeId,
            flashcardPoolSize = poolSize,
        )
    }

    /**
     * Bare-pool deck print for callers without authored
     * positions: every pool question is unpositioned, so the
     * pool appends after the native cards (legacy order).
     */
    @JvmName("deckWithExamGradePool")
    fun deck(
        deck: Deck,
        options: PrintOptions,
        mode: DeckPrintMode? = null,
        shuffleSeed: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
        examGradePool: List<ExamQuestion>,
    ): PrintDocument = deck(
        deck, options, mode, shuffleSeed, nowMs,
        examGradeEntries = examGradePool.map {
            PreservedPrintQuestion(it)
        },
    )

    /** Question blocks for one deck item, native or exam-grade. */
    private fun deckItemBlocks(
        number: Int,
        item: DeckPrintItem,
        options: PrintOptions,
        points: Double? = null,
        showPoints: Boolean = true,
    ): List<PrintBlock> = when (item) {
        is DeckPrintItem.Native -> listOf(
            questionBlock(
                number, item.question, options,
                points = if (showPoints) points else null,
            ),
        )
        // Deck print keeps authored option order like native cards;
        // ordering items and matching rights still shuffle inside
        // examQuestionBlocks so the answer never leaks by position.
        is DeckPrintItem.ExamGrade -> examQuestionBlocks(
            number, item.question, options,
            shuffleSeed = 42L, shuffleChoiceOptions = false,
            showPoints = showPoints,
        )
    }

    /** Answer-key blocks for one deck item, native or exam-grade. */
    private fun deckItemAnswerKey(
        number: Int,
        item: DeckPrintItem,
    ): List<PrintBlock> = when (item) {
        is DeckPrintItem.Native ->
            listOf(answerKeyEntry(number, item.question))
        is DeckPrintItem.ExamGrade ->
            examAnswerKeyBlocks(number, item.question)
    }

    /**
     * Flashcard front: the prompt plus its display payload, shuffled
     * under the question id (web `flashcardDisplay`) so a re-print is
     * identical and stored answer order never leaks. Every payload
     * field prints (#112) — options, ordering items, matching lists,
     * word-bank pool.
     */
    fun flashcardFront(question: Question): PrintText {
        val lines = mutableListOf(promptText(question.question))
        val id = question.id.value
        fun lettered(values: List<String>) {
            values.forEachIndexed { index, value ->
                lines += PrintText.plain("${'A' + index}. ") +
                    textWithoutImages(value)
            }
        }
        when (question.type) {
            QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT ->
                lettered(FlashcardSelection.seededShuffle(question.options, id))
            QuestionType.TRUE_FALSE -> lettered(listOf("True", "False"))
            QuestionType.ORDERING ->
                FlashcardSelection.seededShuffle(question.items, "$id-order")
                    .forEach {
                        lines += PrintText.plain("___  ") +
                            textWithoutImages(it)
                    }
            QuestionType.MATCHING -> {
                val lefts = FlashcardSelection.seededShuffle(
                    question.pairs.map { it.left }, "$id-match-left",
                )
                val rights = FlashcardSelection.seededShuffle(
                    question.pairs.map { it.right }, "$id-match",
                )
                lefts.forEach {
                    lines += PrintText.plain("___  ") +
                        textWithoutImages(it)
                }
                lettered(rights)
            }
            QuestionType.WORD_BANK -> {
                val pool = question.wordBank.ifEmpty { question.blanks }
                if (pool.isNotEmpty()) {
                    lines += FlashcardSelection.seededShuffle(pool, "$id-bank")
                        .map { textWithoutImages(it) }
                        .joinPrintText("  ·  ")
                }
            }
            QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER,
            QuestionType.FLASHCARD -> Unit
        }
        return lines.joinPrintText("\n")
    }

    /**
     * Figures embedded in the flashcard front's payload (options,
     * ordering items, matching lists, word-bank pool), in the
     * same seeded-shuffle order [flashcardFront] prints the text,
     * so they embed on the front instead of alt text in the lines.
     */
    fun flashcardFrontImages(question: Question): List<PrintBlock.Image> {
        val id = question.id.value
        fun imagesOf(values: List<String>): List<PrintBlock.Image> =
            values.flatMap { markdownImages(it) }
        return when (question.type) {
            QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT ->
                imagesOf(FlashcardSelection.seededShuffle(question.options, id))
            QuestionType.ORDERING -> imagesOf(
                FlashcardSelection.seededShuffle(question.items, "$id-order"),
            )
            QuestionType.MATCHING -> imagesOf(
                FlashcardSelection.seededShuffle(
                    question.pairs.map { it.left }, "$id-match-left",
                ),
            ) + imagesOf(
                FlashcardSelection.seededShuffle(
                    question.pairs.map { it.right }, "$id-match",
                ),
            )
            QuestionType.WORD_BANK -> imagesOf(
                FlashcardSelection.seededShuffle(
                    question.wordBank.ifEmpty { question.blanks },
                    "$id-bank",
                ),
            )
            QuestionType.TRUE_FALSE, QuestionType.FILL_BLANK,
            QuestionType.SHORT_ANSWER, QuestionType.FLASHCARD ->
                emptyList()
        }
    }

    /**
     * Figures embedded in the flashcard back's answer/explanation,
     * following the same contribution rules as [flashcardBack]
     * (an omitted explanation contributes no figures either),
     * deduplicated by source.
     */
    fun flashcardBackImages(
        question: Question,
        omitExplanation: Boolean = false,
    ): List<PrintBlock.Image> {
        val answerImages = markdownImages(displayAnswer(question))
        if (omitExplanation) return answerImages
        val explanation = question.explanation
            ?: question.tutor?.whyCorrect
        val explanationImages = explanation
            ?.let { markdownImages(it) } ?: emptyList()
        return (answerImages + explanationImages)
            .distinctBy { it.source }
    }

    /**
     * Flashcard back: the canonical display answer, then the
     * explanation when it adds something the answer does not
     * already say (no duplication, #112). With [omitExplanation]
     * (6+ cards per page, #116) the back is the answer only.
     */
    fun flashcardBack(
        question: Question,
        omitExplanation: Boolean = false,
    ): PrintText = mergeAnswerExplanation(
        answer = textWithoutImages(displayAnswer(question)),
        explanation = question.explanation ?: question.tutor?.whyCorrect,
        omitExplanation = omitExplanation,
    )

    private fun mergeAnswerExplanation(
        answer: PrintText,
        explanation: String?,
        omitExplanation: Boolean,
    ): PrintText {
        if (omitExplanation) {
            return if (answer.isBlank()) PrintText.plain("—") else answer
        }
        val explanation = explanation
            ?.let { textWithoutImages(it) }
            ?.takeIf { it.isNotBlank() }
        // Compare with arrows/punctuation normalized so an
        // explanation that merely restates the answer (web writes
        // "H -> Hydrogen", displayAnswer "H → Hydrogen") prints once.
        fun normalized(text: String): String = text
            .replace("→", "->").replace("⇒", "=>")
            .replace(Regex("\\s+"), " ").trim().lowercase()
        val answerKey = normalized(answer.plainText)
        val explanationKey = explanation?.let { normalized(it.plainText) }
        return when {
            explanation == null -> answer
            answer.isBlank() -> explanation
            explanationKey == answerKey ||
                explanationKey!!.contains(answerKey) -> explanation
            answerKey.contains(explanationKey) -> answer
            else -> answer + "\n" + explanation
        }
    }

    /**
     * Flashcard for a preserved exam-grade question: stimulus,
     * table/chart, assertion/reason and diagram print on the front
     * above the prompt, with the display payload (options, items,
     * matching lists, word bank) shuffled under the question id
     * like native fronts so stored answer order never leaks. The
     * back is the canonical display answer plus explanation and
     * rubric/checklist; answer-only backs (#116) carry none of
     * those extras, in text or figures.
     */
    fun examFlashcard(
        question: ExamQuestion,
        omitExplanation: Boolean = false,
    ): PrintBlock.Flashcard {
        val id = question.id
        val lines = mutableListOf<PrintText>()
        val promptImages = mutableListOf<PrintBlock.Image>()
        fun stimulusLine(label: String?, text: String?) {
            text?.takeIf { it.isNotBlank() }?.let {
                lines += PrintText.plain(label?.let { l -> "$l: " } ?: "") +
                    textWithoutImages(it)
                promptImages += markdownImages(it)
            }
        }
        stimulusLine(null, question.stimulus)
        question.stimulusTable?.let { table ->
            lines += table.columns
                .map { textWithoutImages(it) }
                .joinPrintText(" | ")
            table.rows.forEach { row ->
                lines += row
                    .map { textWithoutImages(it) }
                    .joinPrintText(" | ")
            }
        }
        question.stimulusChart?.let { chart ->
            chart.labels.zip(chart.values).forEach { (label, value) ->
                lines += PrintText.plain(
                    "$label: ${trimPoints(value)}" +
                        (chart.unit?.let { " $it" } ?: ""),
                )
            }
        }
        stimulusLine("Assertion", question.assertion)
        stimulusLine("Reason", question.reason)
        stimulusLine("Diagram", question.diagram)
        val rawPrompt = rawExamPrompt(question)
        lines += promptText(rawPrompt)
        promptImages += markdownImages(rawPrompt) +
            question.parts.flatMap { part ->
                part.options.flatMap { markdownImages(it) }
            } +
            (question.tier2?.options
                ?.flatMap { markdownImages(it) } ?: emptyList())

        val fixedOrder = question.type in setOf(
            ExamQuestionType.ERROR_SPOTTING,
            ExamQuestionType.ASSERTION_REASON,
            ExamQuestionType.TRUE_FALSE,
        )
        val frontImages = mutableListOf<PrintBlock.Image>()
        fun lettered(values: List<String>) {
            values.forEachIndexed { index, value ->
                lines += PrintText.plain("${'A' + index}. ") +
                    textWithoutImages(value)
            }
            frontImages += values.flatMap { markdownImages(it) }
        }
        when {
            question.type == ExamQuestionType.TRUE_FALSE ->
                lettered(listOf("True", "False"))
            question.type == ExamQuestionType.ORDERING ||
                question.type == ExamQuestionType.RANKING -> {
                val items = FlashcardSelection.seededShuffle(
                    question.items, "$id-order",
                )
                items.forEach {
                    lines += PrintText.plain("___  ") +
                        textWithoutImages(it)
                }
                frontImages += items.flatMap { markdownImages(it) }
            }
            question.pairs.isNotEmpty() -> {
                val lefts = FlashcardSelection.seededShuffle(
                    question.pairs.map { it.left }, "$id-match-left",
                )
                val rights = FlashcardSelection.seededShuffle(
                    question.pairs.map { it.right }, "$id-match",
                )
                lefts.forEach {
                    lines += PrintText.plain("___  ") +
                        textWithoutImages(it)
                }
                frontImages += lefts.flatMap { markdownImages(it) }
                lettered(rights)
            }
            question.options.isNotEmpty() -> lettered(
                if (fixedOrder) {
                    question.options
                } else {
                    FlashcardSelection.seededShuffle(question.options, id)
                },
            )
            else -> Unit
        }
        if (question.wordBank.isNotEmpty()) {
            val pool = FlashcardSelection.seededShuffle(
                question.wordBank, "$id-bank",
            )
            lines += pool
                .map { textWithoutImages(it) }
                .joinPrintText("  ·  ")
            frontImages += pool.flatMap { markdownImages(it) }
        }

        val answer = examDisplayAnswer(question)
        val explanation = question.explanation
            ?: question.tutor?.whyCorrect
        var back = mergeAnswerExplanation(
            answer = textWithoutImages(answer),
            explanation = explanation,
            omitExplanation = omitExplanation,
        )
        val backImages = markdownImages(answer).toMutableList()
        if (!omitExplanation) {
            explanation?.let { backImages += markdownImages(it) }
            if (question.rubric.isNotEmpty()) {
                val rubric = "Rubric: " +
                    question.rubric.joinToString("; ") {
                        "${it.criterion} (${trimPoints(it.points)})"
                    }
                back += "\n"
                back += textWithoutImages(rubric)
                backImages += markdownImages(rubric)
            }
            if (question.checklist.isNotEmpty()) {
                val checklist = "Checklist: " +
                    question.checklist.joinToString("; ") {
                        "${it.step} (${trimPoints(it.points)})"
                    }
                back += "\n"
                back += textWithoutImages(checklist)
                backImages += markdownImages(checklist)
            }
        }
        return PrintBlock.Flashcard(
            front = lines.filter { it.isNotBlank() }
                .joinPrintText("\n"),
            back = if (back.isBlank()) PrintText.plain("—") else back,
            promptImages = promptImages.distinctBy { it.source },
            frontImages = frontImages,
            backImages = backImages.distinctBy { it.source },
        )
    }

    // ------------------------------------------------------------ module / course

    /**
     * Preserved checkpoint questions for one container, by
     * question id (checkpoint blocks reference them by id, like
     * native questions). Entries tagged for another container
     * never resolve here; untagged entries resolve by id alone,
     * which is safe because the lookup is id-keyed. First entry
     * wins a duplicated id.
     */
    private fun checkpointExamById(
        entries: List<PreservedPrintQuestion>,
        container: String,
        containerId: String,
    ): Map<String, ExamQuestion> {
        val byId = mutableMapOf<String, ExamQuestion>()
        for (entry in entries) {
            val tagged = entry.container != null ||
                entry.containerId != null
            if (tagged && (entry.container != container ||
                    entry.containerId != containerId)
            ) {
                continue
            }
            byId.putIfAbsent(entry.question.id, entry.question)
        }
        return byId
    }

    /**
     * One assessment's print items in authored order: native
     * questions interleaved with the assessment's preserved
     * exam-grade pool at authored positions (legacy
     * unpositioned append). Assessment entries must carry
     * their container tag — a course list holds every pool, so
     * an untagged entry cannot be scoped to one assessment.
     * An id already carried natively (or by an earlier pool
     * entry) is not printed twice.
     */
    private fun assessmentItems(
        assessment: Assessment,
        entries: List<PreservedPrintQuestion>,
    ): List<DeckPrintItem> {
        val seen = assessment.questions
            .mapTo(mutableSetOf()) { it.id.value }
        val pool = entries.filter {
            it.container == "assessment" &&
                it.containerId == assessment.id.value
        }.mapNotNull { entry ->
            if (seen.add(entry.question.id)) {
                entry.position to DeckPrintItem.ExamGrade(
                    entry.question, entry.position,
                )
            } else {
                null
            }
        }
        return interleaveAuthored(
            native = assessment.questions.map {
                DeckPrintItem.Native(it)
            },
            preserved = pool,
        )
    }

    /**
     * Assessment questions + answer key with continuous
     * numbering across native and preserved items. The key
     * prints whenever anything printed, even when the whole
     * assessment is preserved exam-grade questions.
     */
    private fun appendAssessment(
        blocks: MutableList<PrintBlock>,
        assessment: Assessment,
        options: PrintOptions,
        entries: List<PreservedPrintQuestion>,
        keyHeadingLevel: Int,
        keyPageBreak: Boolean,
    ) {
        val items = assessmentItems(assessment, entries)
        items.forEachIndexed { index, item ->
            blocks += deckItemBlocks(index + 1, item, options)
        }
        if (options.includeAnswerKey && items.isNotEmpty()) {
            if (keyPageBreak) blocks += PrintBlock.PageBreak
            blocks += PrintBlock.Heading(keyHeadingLevel, "Answer key")
            items.forEachIndexed { index, item ->
                blocks += deckItemAnswerKey(index + 1, item)
            }
        }
    }

    /**
     * Standalone module document. [examGradeEntries] is the
     * module's preserved exam-grade checkpoint pool: checkpoint
     * blocks referencing those ids print through the exam
     * rendering instead of dropping, numbered in the same
     * checkpoint sequence as native checkpoints.
     */
    fun module(
        module: StudyModule,
        options: PrintOptions,
        examGradeEntries: List<PreservedPrintQuestion> = emptyList(),
    ): PrintDocument {
        val blocks = mutableListOf<PrintBlock>()
        module.description?.takeIf { it.isNotBlank() }?.let {
            blocks += PrintBlock.Paragraph(richMarkdown(it))
        }
        if (module.objectives.isNotEmpty()) {
            blocks += PrintBlock.Heading(2, "Objectives")
            module.objectives.forEach { blocks += PrintBlock.Bullet(richMarkdown(it)) }
        }
        appendBlocks(
            blocks, module.blocks, module.questions, options,
            checkpointExamById(
                examGradeEntries, "module", module.id.value,
            ),
        )
        if (options.includeNotesLines) {
            blocks += PrintBlock.Heading(2, "Notes")
            blocks += PrintBlock.RuledLines(10)
        }
        return PrintDocument(
            title = module.title,
            subtitle = module.subject,
            subject = module.subject,
            kind = PrintDocumentKind.MODULE,
            blocks = blocks,
            themeId = options.docThemeId,
        )
    }

    /**
     * Course document. [examGradeEntries] carries the preserved
     * exam-grade pools for the course's lessons (checkpoint
     * questions, container `lesson`) and assessments (quiz /
     * final-exam pools, container `assessment`), each tagged
     * with its owner id: lesson checkpoints resolve by id and
     * assessment pools interleave at authored positions, so
     * numbering and answer keys cover every question.
     */
    fun course(
        course: Course,
        options: PrintOptions,
        examGradeEntries: List<PreservedPrintQuestion> = emptyList(),
    ): PrintDocument {
        val blocks = mutableListOf<PrintBlock>()
        course.description?.takeIf { it.isNotBlank() }?.let {
            blocks += PrintBlock.Paragraph(richMarkdown(it))
        }
        if (options.includeToc) {
            blocks += PrintBlock.Heading(1, "Contents")
            course.modules.forEach { module ->
                blocks += PrintBlock.Bullet(module.title)
                module.lessons.forEach { lesson ->
                    blocks += PrintBlock.Bullet(lesson.title, level = 1)
                }
            }
        }
        course.modules.forEach { module ->
            if (options.breaks == PaperBreaks.MODULES) blocks += PrintBlock.PageBreak
            blocks += PrintBlock.Heading(1, module.title)
            module.summary?.takeIf { it.isNotBlank() }?.let {
                blocks += PrintBlock.Paragraph(richMarkdown(it), italic = true)
            }
            module.lessons.forEach { lesson ->
                appendLesson(blocks, lesson, options, examGradeEntries)
            }
            module.quiz?.let { quiz ->
                blocks += PrintBlock.Heading(2, quiz.title)
                appendAssessment(
                    blocks, quiz, options, examGradeEntries,
                    keyHeadingLevel = 3, keyPageBreak = false,
                )
            }
        }
        course.finalExam?.let { exam ->
            blocks += PrintBlock.PageBreak
            blocks += PrintBlock.Heading(1, exam.title)
            appendAssessment(
                blocks, exam, options, examGradeEntries,
                keyHeadingLevel = 1, keyPageBreak = true,
            )
        }
        return PrintDocument(
            title = course.title,
            subtitle = course.subject,
            subject = course.subject,
            kind = PrintDocumentKind.COURSE,
            blocks = blocks,
            themeId = options.docThemeId,
        )
    }

    private fun appendLesson(
        blocks: MutableList<PrintBlock>,
        lesson: Lesson,
        options: PrintOptions,
        examGradeEntries: List<PreservedPrintQuestion> = emptyList(),
    ) {
        if (options.breaks == PaperBreaks.LESSONS) blocks += PrintBlock.PageBreak
        blocks += PrintBlock.Heading(2, lesson.title)
        lesson.summary?.takeIf { it.isNotBlank() }?.let {
            blocks += PrintBlock.Paragraph(richMarkdown(it), italic = true)
        }
        if (lesson.objectives.isNotEmpty()) {
            lesson.objectives.forEach { blocks += PrintBlock.Bullet(richMarkdown(it)) }
        }
        appendBlocks(
            blocks, lesson.blocks, lesson.questions, options,
            checkpointExamById(
                examGradeEntries, "lesson", lesson.id.value,
            ),
        )
    }

    private fun appendBlocks(
        blocks: MutableList<PrintBlock>,
        contentBlocks: List<ContentBlock>,
        questions: List<Question>,
        options: PrintOptions,
        examQuestionsById: Map<String, ExamQuestion> = emptyMap(),
    ) {
        var checkpointNumber = 0
        for (block in contentBlocks) {
            when (block.type) {
                BlockType.MARKDOWN, BlockType.ACTIVITY -> {
                    block.title?.let { blocks += PrintBlock.Heading(3, it) }
                    block.markdown?.let { blocks += markdownToBlocks(it) }
                }
                BlockType.CALLOUT -> {
                    blocks += PrintBlock.Callout(
                        title = (block.title
                            ?: block.tone?.wireName
                                ?.replaceFirstChar { it.uppercase() })
                            ?.let { PrintText.plain(it) },
                        text = richMarkdown(block.markdown.orEmpty()),
                        tone = block.tone?.wireName ?: "info",
                    )
                    // Images inside the callout markdown print as
                    // figures after it, never stripped to alt text.
                    blocks += markdownImages(block.markdown.orEmpty())
                }
                BlockType.EXAMPLE -> {
                    blocks += PrintBlock.Callout(
                        title = PrintText.plain(block.title ?: "Example"),
                        text = richMarkdown(block.markdown.orEmpty()),
                        tone = "example",
                    )
                    blocks += markdownImages(block.markdown.orEmpty())
                }
                BlockType.IMAGE -> {
                    val source = block.url?.trim().orEmpty()
                    if (source.isEmpty()) {
                        // No source to embed: keep the labelled
                        // placeholder line instead of dropping it.
                        blocks += PrintBlock.Paragraph(
                            text = "[Image: ${block.alt ?: block.caption ?: "image"}]",
                            italic = true,
                        )
                    } else {
                        blocks += PrintBlock.Image(
                            source = source,
                            alt = block.alt?.takeIf { it.isNotBlank() },
                            caption = block.caption?.takeIf { it.isNotBlank() },
                        )
                    }
                }
                BlockType.DIVIDER -> blocks += PrintBlock.Divider
                BlockType.CHECKPOINT -> {
                    val question = block.questionId?.let { id ->
                        questions.firstOrNull { it.id == id }
                    }
                    // A checkpoint id the native pool cannot hold
                    // resolves in the preserved exam-grade pool
                    // instead of dropping; native wins a shared
                    // id so a question never prints twice.
                    val examQuestion = if (question == null) {
                        block.questionId?.let {
                            examQuestionsById[it.value]
                        }
                    } else {
                        null
                    }
                    if (question != null) {
                        checkpointNumber++
                        blocks += questionBlock(checkpointNumber, question, options)
                        if (options.includeAnswerKey) {
                            val answer = displayAnswer(question)
                            blocks += PrintBlock.Paragraph(
                                PrintText.plain("Answer: ") +
                                    textWithoutImages(answer),
                                italic = true,
                            )
                            blocks += markdownImages(answer)
                        }
                    } else if (examQuestion != null) {
                        checkpointNumber++
                        // Authored option order like a native
                        // checkpoint; ordering/matching payloads
                        // still shuffle inside examQuestionBlocks.
                        blocks += examQuestionBlocks(
                            checkpointNumber, examQuestion, options,
                            shuffleSeed = 42L,
                            shuffleChoiceOptions = false,
                        )
                        if (options.includeAnswerKey) {
                            blocks += examAnswerKeyBlocks(
                                checkpointNumber, examQuestion,
                            )
                        }
                    }
                }
                else -> appendStructured(blocks, block)
            }
        }
    }

    private fun appendStructured(blocks: MutableList<PrintBlock>, block: ContentBlock) {
        block.title?.let { blocks += PrintBlock.Heading(3, it) }
        when (val data = block.data) {
            is ContentBlockData.Timeline -> data.events.forEach { event ->
                blocks += PrintBlock.Bullet(
                    "${event.date} — ${event.label}" +
                        (event.detail?.let { ": $it" } ?: ""),
                )
            }
            is ContentBlockData.WorkedProblem -> {
                blocks += PrintBlock.Paragraph(richMarkdown(data.problem))
                data.steps.forEachIndexed { index, step ->
                    blocks += PrintBlock.Bullet(
                        PrintText.plain(
                            step.title?.let { "$it: " }
                                ?: "Step ${index + 1}: ",
                        ) + richMarkdown(step.body),
                    )
                }
                data.answer?.let { blocks += PrintBlock.Paragraph("Answer: $it") }
            }
            is ContentBlockData.ComparisonTable -> blocks += PrintBlock.Table.ofStrings(
                columns = data.columns,
                rows = data.rows.map { it.cells },
                rowLabels = data.rows.map { it.label },
            )
            is ContentBlockData.Flowchart -> data.steps.forEachIndexed { index, step ->
                blocks += PrintBlock.Bullet(
                    "${index + 1}. ${step.label}" +
                        (step.detail?.let { " — $it" } ?: "") +
                        (step.branch?.let { " ($it)" } ?: ""),
                )
            }
            is ContentBlockData.Chart -> {
                blocks += PrintBlock.Table.ofStrings(
                    columns = listOf(data.chartType.replaceFirstChar { it.uppercase() }),
                    rows = data.values.map { listOf(formatNumber(it) + (data.unit?.let { u -> " $u" } ?: "")) },
                    rowLabels = data.labels,
                )
                data.questions.forEach { q ->
                    blocks += PrintBlock.Paragraph(richMarkdown(q.question))
                    q.options.forEach { blocks += PrintBlock.Bullet(it, level = 1) }
                }
            }
            is ContentBlockData.ReadingPassage -> {
                data.passage.lines().filter { it.isNotBlank() }.forEach { line ->
                    blocks += PrintBlock.Paragraph(richMarkdown(line))
                }
                data.questions.forEach { q ->
                    blocks += PrintBlock.Paragraph(richMarkdown(q.question))
                    q.options.forEach { blocks += PrintBlock.Bullet(it, level = 1) }
                }
            }
            is ContentBlockData.Vocabulary -> data.entries.forEach { entry ->
                blocks += PrintBlock.Bullet(
                    entry.word +
                        (entry.pronunciation?.let { " ($it)" } ?: "") +
                        " — ${entry.definition}" +
                        (entry.example?.let { " Example: $it" } ?: ""),
                )
            }
            is ContentBlockData.Formula -> {
                blocks += PrintBlock.Callout(title = "Formula", text = data.latex, tone = "definition")
                data.variables.forEach { variable ->
                    blocks += PrintBlock.Bullet("${variable.symbol} — ${variable.meaning}", level = 1)
                }
                data.example?.let { blocks += PrintBlock.Paragraph("Example: $it", italic = true) }
            }
            is ContentBlockData.MindMap -> {
                blocks += PrintBlock.Heading(3, data.center)
                data.branches.forEach { branch ->
                    blocks += PrintBlock.Bullet(branch.label)
                    branch.children.forEach { blocks += PrintBlock.Bullet(it, level = 1) }
                }
            }
            is ContentBlockData.Scenario -> {
                blocks += PrintBlock.Paragraph(richMarkdown(data.situation))
                data.choices.forEach { choice ->
                    blocks += PrintBlock.Bullet("${choice.label}: ${choice.outcome}")
                }
            }
            is ContentBlockData.Unknown -> blocks += PrintBlock.Paragraph(
                "[${block.typeName} block]",
                italic = true,
            )
            null -> block.markdown?.let { blocks += markdownToBlocks(it) }
        }
    }

    // ------------------------------------------------------------ cheat sheet

    fun cheatSheet(sheet: CheatSheet, options: PrintOptions): PrintDocument {
        val blocks = mutableListOf<PrintBlock>()
        for (section in sheet.sections) {
            blocks += PrintBlock.Heading(2, section.title)
            section.points.forEach { point ->
                blocks += PrintBlock.Bullet(richMarkdown(point.text))
            }
        }
        return PrintDocument(
            title = sheet.title,
            subtitle = sheet.subject.ifBlank { null },
            subject = sheet.subject.ifBlank { null },
            kind = PrintDocumentKind.CHEAT_SHEET,
            blocks = blocks,
            themeId = options.docThemeId,
        )
    }

    // ------------------------------------------------------------ exam

    /**
     * Exam paper from native questions, plus the source deck's
     * preserved [examGradeEntries] when printing a deck as an
     * exam: exam-grade items interleave at their authored
     * positions (legacy unpositioned append), keep their own
     * marks, native items score [pointsPerQuestion] each, and
     * numbering / the answer key run continuously across both.
     * The caller filters suspended pool questions (this builder
     * has no deck to ask); authored positions count the native
     * questions handed in, so a caller that filtered suspended
     * natives out shifts later positions by that many slots.
     */
    fun exam(
        title: String,
        subject: String,
        questions: List<Question>,
        options: PrintOptions,
        header: ExamHeader = ExamHeader(),
        pointsPerQuestion: Double = 1.0,
        shuffleSeed: Long? = null,
        examGradeEntries: List<PreservedPrintQuestion> = emptyList(),
        /** Web ExamOptions.showPoints; false hides marks + total. */
        showPoints: Boolean = true,
        footerText: String? = null,
        /** Web ExamOptions.headerText masthead, when saved. */
        headerText: String? = null,
    ): PrintDocument {
        val seen = questions.mapTo(mutableSetOf()) { it.id.value }
        val items: List<DeckPrintItem> = interleaveAuthored(
            native = questions.map { DeckPrintItem.Native(it) },
            preserved = examGradeEntries.mapNotNull { entry ->
                if (seen.add(entry.question.id)) {
                    entry.position to DeckPrintItem.ExamGrade(
                        entry.question, entry.position,
                    )
                } else {
                    null
                }
            },
        )
        val ordered = if (shuffleSeed != null) {
            items.shuffled(Random(shuffleSeed))
        } else {
            items
        }
        val blocks = mutableListOf<PrintBlock>()
        ordered.forEachIndexed { index, item ->
            blocks += deckItemBlocks(
                index + 1, item, options,
                points = pointsPerQuestion, showPoints = showPoints,
            )
        }
        if (options.includeAnswerKey && ordered.isNotEmpty()) {
            blocks += PrintBlock.PageBreak
            blocks += PrintBlock.Heading(1, "Answer key")
            ordered.forEachIndexed { index, item ->
                blocks += deckItemAnswerKey(index + 1, item)
            }
        }
        val totalPoints = questions.size * pointsPerQuestion +
            ordered.filterIsInstance<DeckPrintItem.ExamGrade>()
                .sumOf { it.question.points }
        return PrintDocument(
            title = title,
            subtitle = subject,
            subject = subject,
            kind = PrintDocumentKind.EXAM,
            blocks = blocks,
            examHeader = header.copy(
                totalPoints = if (showPoints) {
                    header.totalPoints ?: totalPoints
                } else {
                    null
                },
            ),
            footerText = footerText,
            headerText = headerText,
            themeId = options.docThemeId,
        )
    }

    /**
     * Bare-pool exam paper for callers without authored
     * positions: the pool appends after the native questions
     * (legacy order).
     */
    @JvmName("examWithExamGradePool")
    fun exam(
        title: String,
        subject: String,
        questions: List<Question>,
        options: PrintOptions,
        header: ExamHeader = ExamHeader(),
        pointsPerQuestion: Double = 1.0,
        shuffleSeed: Long? = null,
        examGradePool: List<ExamQuestion>,
    ): PrintDocument = exam(
        title, subject, questions, options, header,
        pointsPerQuestion, shuffleSeed,
        examGradeEntries = examGradePool.map {
            PreservedPrintQuestion(it)
        },
    )

    /**
     * Proper Exam paper (web Exam Print): sections with stimulus,
     * numbered items with marks, options shuffled with a stable
     * seed (error-spotting/assertion order fixed, matching/diagram
     * lists shuffled), answer lines scaled by type, and a separate
     * answer key page when [PrintOptions.includeAnswerKey] is on.
     * Papers always render light, in the paper's doc theme
     * (35 web themes; unknown ids fall back to classic).
     */
    fun properExam(
        exam: Exam,
        options: PrintOptions,
        header: ExamHeader = ExamHeader(),
        shuffleSeed: Long = 42L,
    ): PrintDocument {
        val blocks = mutableListOf<PrintBlock>()
        var number = 0
        for (section in exam.sections) {
            blocks += PrintBlock.Heading(1, richMarkdown(section.title))
            section.instructions?.takeIf { it.isNotBlank() }?.let {
                blocks += PrintBlock.Paragraph(richMarkdown(it), italic = true)
            }
            section.stimulus?.takeIf { it.isNotBlank() }?.let {
                blocks += PrintBlock.Callout(
                    title = null,
                    text = richMarkdown(it),
                    tone = "info",
                )
                blocks += markdownImages(it)
            }
            for (question in section.questions) {
                number++
                blocks += examQuestionBlocks(
                    number, question, options, shuffleSeed,
                )
            }
        }
        if (options.includeAnswerKey && exam.questions.isNotEmpty()) {
            blocks += PrintBlock.PageBreak
            blocks += PrintBlock.Heading(1, "Answer key")
            exam.questions.forEachIndexed { index, question ->
                blocks += examAnswerKeyBlocks(index + 1, question)
            }
        }
        return PrintDocument(
            title = exam.title,
            subtitle = exam.subject,
            subject = exam.subject,
            kind = PrintDocumentKind.EXAM,
            blocks = blocks,
            examHeader = header.copy(
                instructions = header.instructions
                    ?: exam.instructions.takeIf { it.isNotBlank() },
                totalPoints = header.totalPoints ?: exam.totalPoints,
                timeLimitMinutes = header.timeLimitMinutes
                    ?: exam.timeLimitMinutes,
            ),
            // The paper's own doc theme (web EXAM_THEMES); an
            // explicit studio choice in options wins at render.
            themeId = exam.theme,
        )
    }

    private fun trimPoints(points: Double): String =
        if (points == points.toLong().toDouble()) {
            points.toLong().toString()
        } else {
            points.toString()
        }

    /**
     * Answer-key blocks for one exam-grade question: the canonical
     * display answer, explanation, and rubric/checklist when the
     * type carries them. Shared by Proper Exam papers and deck
     * print so a preserved question keys identically everywhere.
     */
    private fun examAnswerKeyBlocks(
        number: Int,
        question: ExamQuestion,
    ): List<PrintBlock> {
        val blocks = mutableListOf<PrintBlock>()
        val answer = examDisplayAnswer(question)
        val explanation = question.explanation
            ?: question.tutor?.whyCorrect
        blocks += PrintBlock.AnswerKeyEntry(
            number = number,
            answer = textWithoutImages(answer),
            explanation = explanation?.let { textWithoutImages(it) },
            answerImages = markdownImages(answer),
            explanationImages = explanation
                ?.let { markdownImages(it) } ?: emptyList(),
        )
        if (question.rubric.isNotEmpty()) {
            val rubric = "Rubric: " + question.rubric.joinToString("; ") {
                "${it.criterion} (${trimPoints(it.points)})"
            }
            blocks += PrintBlock.Bullet(textWithoutImages(rubric))
            blocks += markdownImages(rubric)
        }
        if (question.checklist.isNotEmpty()) {
            val checklist = "Checklist: " +
                question.checklist.joinToString("; ") {
                    "${it.step} (${trimPoints(it.points)})"
                }
            blocks += PrintBlock.Bullet(textWithoutImages(checklist))
            blocks += markdownImages(checklist)
        }
        return blocks
    }

    /** Prompt with multi-part / two-tier / grid payloads inlined. */
    private fun rawExamPrompt(question: ExamQuestion): String =
        buildString {
            append(question.question)
            if (question.type == ExamQuestionType.MULTI_PART &&
                question.parts.isNotEmpty()
            ) {
                question.parts.forEach { part ->
                    append("\n${part.label} ${part.question}")
                    part.points?.let { append(" (${trimPoints(it)})") }
                    if (part.options.isNotEmpty()) {
                        append(
                            part.options.joinToString(
                                prefix = "\n   ",
                                separator = "\n   ",
                            ) { removeMarkdownImages(it) },
                        )
                    }
                }
            }
            if (question.type == ExamQuestionType.TWO_TIER) {
                question.tier2?.let { tier2 ->
                    append("\nTier 2: ${tier2.question}")
                    append(
                        tier2.options.joinToString(
                            prefix = "\n   ",
                            separator = "\n   ",
                        ) { removeMarkdownImages(it) },
                    )
                }
            }
            if (question.type == ExamQuestionType.GRID_SELECTION) {
                question.grid?.let { grid ->
                    append(
                        "\nRows: ${grid.rows.joinToString(", ")}" +
                            "\nColumns: ${grid.columns.joinToString(", ")}",
                    )
                }
            }
        }

    private fun examQuestionBlocks(
        number: Int,
        question: ExamQuestion,
        options: PrintOptions,
        shuffleSeed: Long,
        shuffleChoiceOptions: Boolean = true,
        showPoints: Boolean = true,
    ): List<PrintBlock> {
        val blocks = mutableListOf<PrintBlock>()
        question.stimulus?.takeIf { it.isNotBlank() }?.let {
            blocks += PrintBlock.Callout(null, richMarkdown(it), "info")
            blocks += markdownImages(it)
        }
        question.stimulusTable?.let { table ->
            // Rich cells, as a markdown table prints: an inline
            // code span in a stimulus cell keeps its mono run
            // instead of flattening to document-face text.
            blocks += PrintBlock.Table(
                columns = table.columns.map(::richMarkdown),
                rows = table.rows.map { row ->
                    row.map(::richMarkdown)
                },
            )
        }
        question.stimulusChart?.let { chart ->
            blocks += PrintBlock.Table.ofStrings(
                columns = listOf("Label", chart.unit ?: "Value"),
                rows = chart.labels.zip(chart.values).map { (label, value) ->
                    listOf(label, trimPoints(value))
                },
            )
        }
        question.assertion?.let {
            blocks += PrintBlock.Paragraph(
                PrintText.plain("Assertion: ") + richMarkdown(it),
            )
            blocks += markdownImages(it)
        }
        question.reason?.let {
            blocks += PrintBlock.Paragraph(
                PrintText.plain("Reason: ") + richMarkdown(it),
            )
            blocks += markdownImages(it)
        }
        question.diagram?.let {
            blocks += PrintBlock.Callout(
                PrintText.plain("Diagram"), richMarkdown(it), "info",
            )
            blocks += markdownImages(it)
        }
        val rawPrompt = rawExamPrompt(question)
        val prompt = promptText(rawPrompt)
        val fixedOrder = question.type in setOf(
            ExamQuestionType.ERROR_SPOTTING,
            ExamQuestionType.ASSERTION_REASON,
            ExamQuestionType.TRUE_FALSE,
        )
        val rawOptions = when {
            question.type == ExamQuestionType.TRUE_FALSE ->
                listOf("True", "False")
            question.type == ExamQuestionType.ORDERING ||
                question.type == ExamQuestionType.RANKING ->
                question.items.shuffled(Random(shuffleSeed + number))
            question.options.isEmpty() -> emptyList()
            // Deck print keeps authored choice order (native cards
            // do); ordering/ranking items above and matching rights
            // below shuffle regardless, or position leaks the answer.
            fixedOrder || !shuffleChoiceOptions -> question.options
            else -> question.options
                .shuffled(Random(shuffleSeed + number))
        }
        val orderingPrefix =
            question.type == ExamQuestionType.ORDERING ||
                question.type == ExamQuestionType.RANKING
        val printedOptions = rawOptions.map {
            val text = textWithoutImages(it)
            if (orderingPrefix) {
                PrintText.plain("___  ") + text
            } else {
                text
            }
        }
        val answerLines = when (question.type) {
            ExamQuestionType.ESSAY -> 14
            ExamQuestionType.SHORT_RESPONSE,
            ExamQuestionType.PRACTICAL_TASK -> 8
            ExamQuestionType.FILL_BLANK, ExamQuestionType.SHORT_ANSWER,
            ExamQuestionType.FLASHCARD, ExamQuestionType.COMPUTATION,
            ExamQuestionType.SENTENCE_CORRECTION,
            ExamQuestionType.CLOZE_PASSAGE ->
                options.answerLines.coerceIn(1, 8)
            ExamQuestionType.MULTI_PART ->
                (question.parts.size * 2).coerceIn(2, 12)
            else -> 0
        }
        val shuffledRights = question.pairs.map { it.right }
            .shuffled(Random(shuffleSeed + number))
        blocks += PrintBlock.QuestionBlock(
            number = number,
            prompt = prompt,
            options = printedOptions,
            points = if (showPoints) question.points else null,
            answerLines = answerLines,
            wordBank = question.wordBank.map(::textWithoutImages),
            matchLeft = question.pairs.map { textWithoutImages(it.left) },
            matchRight = shuffledRights.map(::textWithoutImages),
            promptImages = markdownImages(rawPrompt) +
                question.parts.flatMap { part ->
                    part.options.flatMap { markdownImages(it) }
                } +
                (question.tier2?.options
                    ?.flatMap { markdownImages(it) } ?: emptyList()),
            optionImages = rawOptions.map { markdownImages(it) },
            wordBankImages = question.wordBank
                .flatMap { markdownImages(it) },
            matchImages = question.pairs
                .flatMap { markdownImages(it.left) } +
                shuffledRights.flatMap { markdownImages(it) },
        )
        return blocks
    }

    private fun examDisplayAnswer(question: ExamQuestion): String =
        when (question.type) {
            ExamQuestionType.MULTIPLE_SELECT,
            ExamQuestionType.GRID_SELECTION ->
                question.correctOptions.joinToString(", ")
                    .ifBlank { question.answer }
            ExamQuestionType.ORDERING, ExamQuestionType.RANKING ->
                question.items.mapIndexed { i, item -> "${i + 1}. $item" }
                    .joinToString("  ").ifBlank { question.answer }
            ExamQuestionType.MATCHING,
            ExamQuestionType.DIAGRAM_LABELLING ->
                question.pairs.joinToString("; ") { "${it.left} → ${it.right}" }
                    .ifBlank { question.answer }
            ExamQuestionType.WORD_BANK, ExamQuestionType.CLOZE_PASSAGE ->
                question.blanks.joinToString(", ").ifBlank { question.answer }
            ExamQuestionType.MULTI_PART ->
                question.parts.joinToString("; ") {
                    "${it.label} ${it.answer}"
                }.ifBlank { question.answer }
            ExamQuestionType.COMPUTATION -> question.numeric?.let { numeric ->
                buildString {
                    append(trimPoints(numeric.value))
                    numeric.unit?.let { append(" $it") }
                    numeric.tolerance?.let { append(" (±${trimPoints(it)})") }
                }
            } ?: question.answer
            ExamQuestionType.TWO_TIER -> buildString {
                append(question.answer)
                question.tier2?.let { append(" — because: ${it.answer}") }
            }
            else -> question.answer
        }

    /**
     * Assessment as an exam paper, with the assessment's
     * preserved exam-grade pool interleaved at authored
     * positions. Entries are the assessment's own pool (the
     * caller fetched one container), so container tags are
     * not consulted here.
     */
    fun assessmentExam(
        assessment: Assessment,
        subject: String,
        options: PrintOptions,
        header: ExamHeader = ExamHeader(),
        examGradeEntries: List<PreservedPrintQuestion> = emptyList(),
    ): PrintDocument = exam(
        title = assessment.title,
        subject = subject,
        questions = assessment.questions,
        options = options,
        header = header.copy(timeLimitMinutes = assessment.timeLimitMinutes),
        examGradeEntries = examGradeEntries,
    )

    // ------------------------------------------------------------ questions

    fun questionBlock(
        number: Int,
        question: Question,
        options: PrintOptions,
        points: Double? = null,
        matchShuffleSeed: Long = 42L,
    ): PrintBlock.QuestionBlock {
        val prompt = promptText(question.question)
        val block = when (question.type) {
            QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT ->
                PrintBlock.QuestionBlock(
                    number = number,
                    prompt = prompt,
                    options = question.options
                        .map { textWithoutImages(it) },
                    points = points,
                    optionImages = question.options
                        .map { markdownImages(it) },
                )
            QuestionType.TRUE_FALSE -> PrintBlock.QuestionBlock(
                number = number,
                prompt = prompt,
                options = listOf("True", "False")
                    .map { PrintText.plain(it) },
                points = points,
            )
            QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> PrintBlock.QuestionBlock(
                number = number,
                prompt = prompt,
                points = points,
                answerLines = options.answerLines.coerceIn(0, 8),
            )
            QuestionType.FLASHCARD -> PrintBlock.QuestionBlock(
                number = number,
                prompt = prompt,
                points = points,
                answerLines = options.answerLines.coerceIn(0, 8),
            )
            QuestionType.ORDERING -> {
                // Items print shuffled (deterministic) with a
                // blank to number; item figures follow the item.
                val shuffled = question.items
                    .shuffled(Random(matchShuffleSeed + number))
                PrintBlock.QuestionBlock(
                    number = number,
                    prompt = prompt,
                    options = shuffled.map {
                        PrintText.plain("___  ") + textWithoutImages(it)
                    },
                    points = points,
                    optionImages = shuffled
                        .map { markdownImages(it) },
                )
            }
            QuestionType.MATCHING -> {
                val shuffledRights = question.pairs.map { it.right }
                    .shuffled(Random(matchShuffleSeed + number))
                PrintBlock.QuestionBlock(
                    number = number,
                    prompt = prompt,
                    points = points,
                    matchLeft = question.pairs
                        .map { textWithoutImages(it.left) },
                    matchRight = shuffledRights
                        .map { textWithoutImages(it) },
                    matchImages = question.pairs
                        .flatMap { markdownImages(it.left) } +
                        shuffledRights
                            .flatMap { markdownImages(it) },
                )
            }
            QuestionType.WORD_BANK -> PrintBlock.QuestionBlock(
                number = number,
                prompt = prompt,
                points = points,
                wordBank = question.wordBank
                    .map { textWithoutImages(it) },
                answerLines = 0,
                wordBankImages = question.wordBank
                    .flatMap { markdownImages(it) },
            )
        }
        return block.copy(
            promptImages = markdownImages(question.question),
        )
    }

    fun answerKeyEntry(number: Int, question: Question): PrintBlock.AnswerKeyEntry {
        val answer = displayAnswer(question)
        val explanation = question.explanation
            ?: question.tutor?.whyCorrect
        return PrintBlock.AnswerKeyEntry(
            number = number,
            answer = textWithoutImages(answer),
            explanation = explanation?.let { textWithoutImages(it) },
            answerImages = markdownImages(answer),
            explanationImages = explanation
                ?.let { markdownImages(it) } ?: emptyList(),
        )
    }

    /** Human-readable correct answer for keys/flashcard backs. */
    fun displayAnswer(question: Question): String = when (question.type) {
        QuestionType.MULTIPLE_SELECT ->
            question.correctOptions.joinToString(", ").ifBlank { question.canonicalAnswer() }
        QuestionType.ORDERING ->
            question.items.mapIndexed { i, item -> "${i + 1}. $item" }.joinToString("  ")
                .ifBlank { question.canonicalAnswer() }
        QuestionType.MATCHING ->
            question.pairs.joinToString("; ") { "${it.left} → ${it.right}" }
                .ifBlank { question.canonicalAnswer() }
        QuestionType.WORD_BANK ->
            question.blanks.joinToString(", ").ifBlank { question.canonicalAnswer() }
        else -> question.answer
    }

    // ------------------------------------------------------------ markdown-lite

    /**
     * Markdown → print blocks: fenced code, display math,
     * headings, bullets, numbered lists, quotes, tables, rules
     * and paragraphs.
     * Block markers follow the reader (`feature/reader`
     * Markdown.kt `parseBlocks`) so the same content classifies
     * the same way on screen and on paper: a fence is verbatim
     * code, a `$$…$$` line is a display-math block, a heading
     * needs its space (`#hashtag` is a paragraph), a quote
     * needs no space (`>text`) and keeps the structure inside
     * it, `+` is a list marker, ordered items renumber from
     * the list's first marker, and a rule is any of `---` /
     * `***` / `___` / `- - -`. Inline markup is stripped for
     * print (bold / italic / links keep their text; LaTeX keeps
     * its source so no content is silently lost), except inline
     * code spans, which keep their identity as mono runs (see
     * [richMarkdown]) as the reader renders them. Table detection
     * is the reader's lenient one (`isTableStart`): outer pipes
     * are optional and the separator may use short dashes /
     * alignment colons, so a table the reader shows as a table
     * also prints as one.
     */
    fun markdownToBlocks(markdown: String): List<PrintBlock> {
        val blocks = mutableListOf<PrintBlock>()
        val lines = markdown.lines()
        var i = 0
        var paragraph = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                // Inline/standalone markdown images become real
                // figure blocks in reading order (web prints them
                // in the flow); the text around them stays text.
                blocks += splitMarkdownImages(paragraph.joinToString(" "))
                paragraph = mutableListOf()
            }
        }
        while (i < lines.size) {
            val line = lines[i].trim()
            val heading = HEADING.matchEntire(line)
            when {
                line.isEmpty() -> flushParagraph()
                // Reader fence: body lines are verbatim until a
                // closing fence or end of input (an unclosed
                // fence is still code). Without this the fence
                // lines joined the paragraph, the language
                // printed as text, and code lines that look
                // like markdown (`# comment`, `- item`) printed
                // as headings and bullets.
                line.startsWith("```") -> {
                    flushParagraph()
                    val language = line.removePrefix("```").trim()
                        .takeIf { it.isNotEmpty() }
                    i++
                    val body = mutableListOf<String>()
                    while (i < lines.size &&
                        !lines[i].trim().startsWith("```")
                    ) {
                        body += lines[i]
                        i++
                    }
                    if (i < lines.size) i++ // closing fence
                    blocks += PrintBlock.Code(
                        code = body.joinToString("\n").trimEnd('\n'),
                        language = language,
                    )
                    continue
                }
                // Reader display math: a line starting `$$` is
                // its own block, single-line (`$$x^2$$`) or
                // spanning lines until a line ending `$$` (an
                // unclosed block consumes to end of input, as
                // an unclosed fence does). Without this the
                // delimiters joined the paragraph and printed
                // literally around the formula. Inline `$$…$$`
                // mid-paragraph stays inline, as in the reader.
                line.startsWith("$$") -> {
                    flushParagraph()
                    val rest = line.removePrefix("$$")
                    if (rest.endsWith("$$") && rest.length >= 2) {
                        blocks += PrintBlock.DisplayMath(
                            rest.removeSuffix("$$").trim(),
                        )
                        i++
                    } else {
                        val body = StringBuilder(rest)
                        i++
                        while (i < lines.size &&
                            !lines[i].trim().endsWith("$$")
                        ) {
                            body.append('\n').append(lines[i])
                            i++
                        }
                        if (i < lines.size) {
                            body.append('\n').append(
                                lines[i].trim().removeSuffix("$$"),
                            )
                            i++
                        }
                        blocks += PrintBlock.DisplayMath(
                            body.toString().trim(),
                        )
                    }
                    continue
                }
                heading != null -> {
                    flushParagraph()
                    blocks += PrintBlock.Heading(
                        // Print heading styles stop at 3; reader
                        // levels 4–6 print at the smallest size.
                        level = heading.groupValues[1].length
                            .coerceAtMost(3),
                        text = richMarkdown(
                            heading.groupValues[2].trim(),
                        ),
                    )
                }
                line.startsWith(">") -> {
                    flushParagraph()
                    // Reader quote: consecutive `>` lines are
                    // one quote, the space after `>` is
                    // optional, and the inner lines parse as
                    // blocks of their own — a heading, list,
                    // code fence, table, display math or nested
                    // `>>` quote inside keeps its structure
                    // (PrintBlock.Quote) instead of flattening
                    // to callout text with its markers showing.
                    // A quote of plain paragraphs keeps the
                    // established callout look, line breaks and
                    // all; a bare `>` is a blank line inside it.
                    val quoted = mutableListOf<String>()
                    while (i < lines.size &&
                        lines[i].trim().startsWith(">")
                    ) {
                        quoted += lines[i].trim()
                            .removePrefix(">").removePrefix(" ")
                        i++
                    }
                    val children =
                        markdownToBlocks(quoted.joinToString("\n"))
                    blocks += if (
                        children.all { it is PrintBlock.Paragraph }
                    ) {
                        PrintBlock.Callout(
                            title = null,
                            text = quoted.map { inner ->
                                var text = inner
                                while (text.startsWith(">")) {
                                    text = text.removePrefix(">")
                                        .removePrefix(" ")
                                }
                                richMarkdown(text)
                            }.joinPrintText("\n").trim(),
                            tone = "info",
                        )
                    } else {
                        PrintBlock.Quote(children)
                    }
                    continue
                }
                // Reader order: a quote line wins over a table
                // header, a table header wins over a list item
                // (`- a | b` over a separator is a table there).
                isTableStart(lines, i) -> {
                    flushParagraph()
                    val header = splitTableRow(line)
                    val rows = mutableListOf<List<PrintText>>()
                    i += 2 // header + separator
                    while (i < lines.size && lines[i].isNotBlank() &&
                        lines[i].contains('|')
                    ) {
                        val cells = splitTableRow(lines[i])
                        // Pad short rows / truncate long ones to
                        // the header width, as the reader does.
                        rows.add(
                            List(header.size) { index ->
                                cells.getOrElse(index) {
                                    PrintText.EMPTY
                                }
                            },
                        )
                        i++
                    }
                    blocks += PrintBlock.Table(columns = header, rows = rows)
                    continue
                }
                RULE.matches(line) -> {
                    flushParagraph()
                    blocks += PrintBlock.Divider
                }
                LIST_ITEM.matchEntire(lines[i]) != null -> {
                    flushParagraph()
                    // Reader list: one consecutive run of items
                    // is one list, and its first marker decides
                    // ordered-ness and the start number — later
                    // authored numbers are ignored and items
                    // renumber start, start+1, … in run order
                    // (nested items included), exactly as the
                    // reader renders them. Lazy `1. / 1. / 1.`
                    // numbering therefore prints 1/2/3, a list
                    // starting at `3.` prints 3/4/5, and a run
                    // opening with `-` bullets every item even
                    // if a later line is authored `1.`. A blank
                    // line ends the run, so the next list starts
                    // from its own first marker.
                    val first = LIST_ITEM.matchEntire(lines[i])!!
                    val ordered = first.groupValues[2].first().isDigit()
                    val start = if (ordered) {
                        first.groupValues[2].trimEnd('.', ')')
                            .toIntOrNull() ?: 1
                    } else {
                        1
                    }
                    var index = 0
                    while (i < lines.size) {
                        val match =
                            LIST_ITEM.matchEntire(lines[i]) ?: break
                        var text = match.groupValues[3].trim()
                        i++
                        // Reader continuation: lines indented
                        // under the item belong to it, not to a
                        // following paragraph.
                        while (i < lines.size &&
                            lines[i].isNotBlank() &&
                            lines[i].startsWith("  ") &&
                            LIST_ITEM.matchEntire(lines[i]) == null
                        ) {
                            text += " " + lines[i].trim()
                            i++
                        }
                        val indent = match.groupValues[1]
                            .replace("\t", "  ").length
                        blocks += PrintBlock.Bullet(
                            richMarkdown(text),
                            level = (indent / 2).coerceAtMost(3),
                            marker = if (ordered) {
                                "${start + index}."
                            } else {
                                null
                            },
                        )
                        index++
                    }
                    continue
                }
                else -> paragraph += line
            }
            i++
        }
        flushParagraph()
        return blocks
    }

    /** Reader heading (`feature/reader` Markdown.kt): 1–6
     * hashes, a required space, optional closing hashes. */
    private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*$""")

    /** Reader rule: three or more of the same `-` / `*` / `_`,
     * optionally spaced (`- - -`). */
    private val RULE = Regex("""^([-*_])(\s*\1){2,}$""")

    /** Reader list item, plus the authored `•` bullet print
     * has always accepted: indent, `-` / `*` / `+` / `•` or
     * `1.` / `1)` marker, required whitespace, item text. */
    private val LIST_ITEM = Regex("""^(\s*)([-*+•]|\d+[.)])\s+(.*)$""")

    /** Reader table separator (`feature/reader` Markdown.kt):
     * only spaces, colons, dashes and pipes, outer pipes
     * optional; the dash itself is required by [isTableStart]. */
    private val TABLE_SEPARATOR = Regex("""^\|?[\s:|-]+\|?$""")

    /**
     * Reader table start: the header line contains a `|` and
     * the next line is a separator. A plain paragraph over a
     * `---` divider has no `|` in its first line, so it stays
     * a paragraph + divider, never a one-column table.
     */
    private fun isTableStart(lines: List<String>, i: Int): Boolean {
        if (i + 1 >= lines.size) return false
        val separator = lines[i + 1].trim()
        return lines[i].contains('|') && separator.contains('-') &&
            TABLE_SEPARATOR.matches(separator)
    }

    /**
     * Reader row split: strip one leading pipe and one
     * trailing pipe (a trailing `\|` is cell content, not a
     * border), split on unescaped pipes, and `\|` becomes a
     * literal `|` inside its cell. Cells then strip inline
     * markdown like every other printed text.
     */
    private fun splitTableRow(line: String): List<PrintText> {
        var row = line.trim()
        if (row.startsWith("|")) row = row.substring(1)
        if (row.endsWith("|") && !row.endsWith("\\|")) {
            row = row.dropLast(1)
        }
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var j = 0
        while (j < row.length) {
            when {
                row[j] == '\\' && j + 1 < row.length &&
                    row[j + 1] == '|' -> {
                    current.append('|')
                    j += 2
                }
                row[j] == '|' -> {
                    cells += current.toString().trim()
                    current.clear()
                    j++
                }
                else -> {
                    current.append(row[j])
                    j++
                }
            }
        }
        cells += current.toString().trim()
        return cells.map { richMarkdown(it) }
    }

    /**
     * One markdown link/image construct found by [scanMarkdown]:
     * [label] is the bracket text (image alt / link text),
     * [destination] the source/url, and [start] until [end]
     * (exclusive) the span it occupied in the source text.
     */
    private data class MarkdownConstruct(
        val label: String,
        val destination: String,
        val start: Int,
        val end: Int,
    )

    /**
     * Every markdown construct of one kind in [text], in order.
     *
     * Print-local port of the reader's balanced link scanner
     * (`feature/reader` Markdown.kt): `:feature:print` must not
     * depend on `:feature:reader`, so the scan lives here too
     * rather than being shared. The label scan is
     * bracket-balanced (`![see [1]](img.png)`) and the
     * destination scan is paren-balanced, so sources that
     * legitimately contain parentheses — `img_(1).png`,
     * Wikipedia's `…/wiki/Foo_(bar)` — are not truncated at the
     * first `)` with a stray `)` left in the printed text.
     * Angle-bracket destinations (`![alt](<source>)`), an
     * optional quoted title after the destination, and `\(` /
     * `\)` escapes in the destination are honoured.
     *
     * Anything the balanced scan cannot make sense of falls
     * back to the legacy regex reading at the same position
     * ([legacyMarkdownAt]), so content that parsed before
     * still parses the same way. [stripLenient] selects which
     * legacy reading that is: image extraction used the strict
     * `![alt](source "title")` pattern, while [stripMarkdown]
     * used the lenient `![alt](anything)` / `[label](anything)`
     * patterns that also accept an empty or space-containing
     * destination.
     */
    private fun scanMarkdown(
        text: String,
        image: Boolean,
        stripLenient: Boolean,
    ): List<MarkdownConstruct> {
        val constructs = mutableListOf<MarkdownConstruct>()
        var i = 0
        while (i < text.length) {
            val starts = if (image) {
                text[i] == '!' && i + 1 < text.length && text[i + 1] == '['
            } else {
                text[i] == '['
            }
            // An escaped opener is literal text, as in the
            // reader: `\![alt](img.png)` prints as `!alt` (the
            // bracketed part is then a plain link), never as a
            // figure, and `\[label](url)` is not a link. An
            // even run of backslashes (`\\![alt](img.png)`) is
            // an escaped backslash followed by a real image.
            val construct = if (starts && !isEscapedAt(text, i)) {
                parseMarkdownAt(text, i, image, stripLenient)
            } else {
                null
            }
            if (construct == null) {
                i++
            } else {
                constructs += construct
                i = construct.end
            }
        }
        return constructs
    }

    /** Every markdown image construct in [text], in order. */
    private fun scanMarkdownImages(text: String): List<MarkdownConstruct> =
        scanMarkdown(text, image = true, stripLenient = false)

    /** True when [index] is preceded by an odd run of
     * backslashes, i.e. the character there is escaped. */
    private fun isEscapedAt(text: String, index: Int): Boolean {
        var backslashes = 0
        var j = index - 1
        while (j >= 0 && text[j] == '\\') {
            backslashes++
            j--
        }
        return backslashes % 2 == 1
    }

    /**
     * A link/image construct at [start] (the `!` for an image,
     * the `[` for a link), or null when the text there is not
     * one under either the balanced scan or the legacy reading.
     */
    private fun parseMarkdownAt(
        text: String,
        start: Int,
        image: Boolean,
        stripLenient: Boolean,
    ): MarkdownConstruct? {
        val bracket = if (image) start + 1 else start
        var close = -1
        var depth = 0
        var j = bracket + 1
        while (j < text.length) {
            when (text[j]) {
                '\\' -> j++
                '[' -> depth++
                ']' -> if (depth == 0) {
                    close = j
                    break
                } else {
                    depth--
                }
            }
            j++
        }
        if (close >= 0 && close + 1 < text.length && text[close + 1] == '(') {
            val label = text.substring(bracket + 1, close)
            // An empty image alt always parsed; an empty link
            // label stayed literal under the legacy strip
            // pattern (`[^\]]+`), so it still does.
            if (image || label.isNotEmpty()) {
                parseMarkdownDestination(text, close + 2)?.let { (destination, end) ->
                    return MarkdownConstruct(label, destination, start, end)
                }
            }
        }
        return legacyMarkdownAt(text, start, image, stripLenient)
    }

    /**
     * Link destination starting just after `](`: returns the
     * destination and the index just past the closing `)`, or
     * null when the text is not a well-formed destination (the
     * caller then falls back to the legacy reading).
     */
    private fun parseMarkdownDestination(
        text: String,
        from: Int,
    ): Pair<String, Int>? {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length) return null
        val destination: String
        if (text[i] == '<') {
            val gt = text.indexOf('>', i + 1)
            if (gt < 0) return null
            destination = text.substring(i + 1, gt)
            i = gt + 1
        } else {
            val destinationStart = i
            var depth = 0
            var destinationEnd = -1
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '\\' && i + 1 < text.length &&
                        text[i + 1] in "()\\" -> i++
                    c == '(' -> depth++
                    c == ')' -> if (depth == 0) {
                        destinationEnd = i
                        break
                    } else {
                        depth--
                    }
                    c.isWhitespace() -> if (depth == 0) {
                        destinationEnd = i
                        break
                    } else {
                        // A space inside unbalanced parens is not
                        // a destination; let the fallback read it.
                        return null
                    }
                }
                i++
            }
            if (destinationEnd < 0) return null
            // Single-pass unescape: sequential replaces would
            // re-read an escaped backslash as escaping the paren
            // after it (`\\\)` is `\)`, not `)`).
            val raw = text.substring(destinationStart, destinationEnd)
            val unescaped = StringBuilder(raw.length)
            var k = 0
            while (k < raw.length) {
                if (raw[k] == '\\' && k + 1 < raw.length &&
                    raw[k + 1] in "()\\"
                ) {
                    unescaped.append(raw[k + 1])
                    k += 2
                } else {
                    unescaped.append(raw[k])
                    k++
                }
            }
            destination = unescaped.toString()
            i = destinationEnd
        }
        if (destination.isEmpty()) return null
        // Optional quoted title between destination and closing paren.
        while (i < text.length && text[i].isWhitespace()) i++
        if (i < text.length && (text[i] == '"' || text[i] == '\'')) {
            val quoteEnd = text.indexOf(text[i], i + 1)
            if (quoteEnd < 0) return null
            i = quoteEnd + 1
            while (i < text.length && text[i].isWhitespace()) i++
        }
        if (i >= text.length || text[i] != ')') return null
        return destination to i + 1
    }

    /**
     * The pre-scanner regex reading of a construct at [start],
     * reproduced without a regex so inputs the balanced scan
     * rejects keep parsing exactly as they did before:
     *
     * - strict image extraction
     *   (`!\[([^\]]*)\]\(\s*([^\s)]+)(?:\s+"[^"]*")?\s*\)`):
     *   alt up to the first `]`, a non-space source, an optional
     *   double-quoted title. This is what keeps an unbalanced
     *   source such as `![alt](img_(1.png)` or an alt with an
     *   unbalanced `[` extracting as it always did.
     * - lenient stripping (`!\[([^\]]*)\]\([^)]*\)` /
     *   `\[([^\]]+)\]\([^)]*\)`): label up to the first `]`,
     *   destination up to the first `)`, empty or
     *   space-containing destinations included.
     */
    private fun legacyMarkdownAt(
        text: String,
        start: Int,
        image: Boolean,
        stripLenient: Boolean,
    ): MarkdownConstruct? {
        val bracket = if (image) start + 1 else start
        val close = text.indexOf(']', bracket + 1)
        if (close < 0 || close + 1 >= text.length || text[close + 1] != '(') {
            return null
        }
        val label = text.substring(bracket + 1, close)
        if (!image && label.isEmpty()) return null
        if (stripLenient) {
            val end = text.indexOf(')', close + 2)
            if (end < 0) return null
            return MarkdownConstruct(
                label = label,
                destination = text.substring(close + 2, end),
                start = start,
                end = end + 1,
            )
        }
        // Strict reading is image extraction only; the link
        // scan is only ever used leniently, for stripping.
        if (!image) return null
        fun isLegacySpace(c: Char): Boolean = c in " \t\n\u000B\u000C\r"
        var i = close + 2
        while (i < text.length && isLegacySpace(text[i])) i++
        val sourceStart = i
        while (i < text.length && !isLegacySpace(text[i]) && text[i] != ')') i++
        if (i == sourceStart) return null
        val source = text.substring(sourceStart, i)
        var k = i
        while (k < text.length && isLegacySpace(text[k])) k++
        if (k < text.length && text[k] == ')') {
            return MarkdownConstruct(label, source, start, k + 1)
        }
        // Optional double-quoted title, which the legacy pattern
        // required whitespace before (an adjacent quote would
        // have been eaten into the source above).
        if (k == i || k >= text.length || text[k] != '"') return null
        val quoteEnd = text.indexOf('"', k + 1)
        if (quoteEnd < 0) return null
        var m = quoteEnd + 1
        while (m < text.length && isLegacySpace(text[m])) m++
        if (m >= text.length || text[m] != ')') return null
        return MarkdownConstruct(label, source, start, m + 1)
    }

    /** [markdown] with every markdown image construct removed. */
    private fun removeMarkdownImages(markdown: String): String {
        val images = scanMarkdownImages(markdown)
        if (images.isEmpty()) return markdown
        val out = StringBuilder(markdown.length)
        var cursor = 0
        for (image in images) {
            out.append(markdown.substring(cursor, image.start))
            cursor = image.end
        }
        out.append(markdown.substring(cursor))
        return out.toString()
    }

    /**
     * Prompt text with its markdown images taken out: the images
     * print as real figures (see [PrintBlock.QuestionBlock
     * .promptImages]), so the alt text must not also sit inline in
     * the prompt. An image-only prompt keeps its alt text as the
     * prompt line, so the numbered item still says what it asks.
     */
    fun promptText(markdown: String): PrintText {
        val images = markdownImages(markdown)
        // Strip line by line: an exam prompt joins sub-questions
        // with newlines, and whole-text stripping could pair
        // underscores/bold markers across those lines. Space
        // runs collapse in the prose only; a code span keeps
        // its spacing verbatim (see PrintText.collapseSpaces).
        val text = removeMarkdownImages(markdown)
            .lines()
            .map { line -> richMarkdown(line).collapseSpaces().trim() }
            .joinPrintText("\n")
            .trim()
        if (images.isEmpty()) return text
        return if (text.isBlank()) {
            PrintText.plain(
                images.mapNotNull { it.alt }.joinToString("; "),
            )
        } else {
            text
        }
    }

    /**
     * Option/answer text with its markdown images taken out
     * entirely: the images print as real figures (see
     * [PrintBlock.QuestionBlock.optionImages] /
     * [PrintBlock.AnswerKeyEntry.answerImages]), so the alt text
     * must not also sit inline. An image-only option/answer
     * leaves blank text next to its figure.
     */
    fun textWithoutImages(markdown: String): PrintText =
        richMarkdown(removeMarkdownImages(markdown))
            .collapseSpaces()
            .trim()

    /** Every markdown image in [markdown], as figure blocks. */
    fun markdownImages(markdown: String): List<PrintBlock.Image> =
        scanMarkdownImages(markdown).map { image ->
            PrintBlock.Image(
                source = image.destination,
                alt = image.label.takeIf { it.isNotBlank() },
            )
        }

    /**
     * Paragraph text split around its markdown images: text segments
     * become paragraphs, images become figures, order preserved.
     * A paragraph with no image is the plain paragraph it always was.
     */
    fun splitMarkdownImages(text: String): List<PrintBlock> {
        val images = scanMarkdownImages(text)
        if (images.isEmpty()) {
            val stripped = richMarkdown(text)
            return if (stripped.isBlank()) {
                emptyList()
            } else {
                listOf(PrintBlock.Paragraph(stripped))
            }
        }
        val blocks = mutableListOf<PrintBlock>()
        var cursor = 0
        for (image in images) {
            val before = richMarkdown(text.substring(cursor, image.start))
            if (before.isNotBlank()) blocks += PrintBlock.Paragraph(before)
            blocks += PrintBlock.Image(
                source = image.destination,
                alt = image.label.takeIf { it.isNotBlank() },
            )
            cursor = image.end
        }
        val after = richMarkdown(text.substring(cursor))
        if (after.isNotBlank()) blocks += PrintBlock.Paragraph(after)
        return blocks
    }

    /**
     * Strip inline markdown, keeping the readable text.
     * Backslash escapes follow the reader (`feature/reader`
     * Markdown.kt `parseInlines`): `\X` for X in
     * [ESCAPABLE_CHARS] prints a literal X that cannot open
     * emphasis, a link or a code span (`\*not italic\*`
     * prints `*not italic*`), while a backslash before any
     * other character — every LaTeX command, `\frac`,
     * `\alpha` — is left exactly as authored.
     */
    fun stripMarkdown(text: String): String =
        richMarkdown(text).plainText

    /**
     * [stripMarkdown] as runs: an inline code span becomes a
     * mono [PrintTextRun] with its content verbatim (markup,
     * LaTeX and spacing inside the backticks are content, as
     * in the reader; tabs expand to four spaces, as fenced
     * code prints), everything else is plain document-face
     * text. The plain text is exactly [stripMarkdown]'s.
     */
    fun richMarkdown(text: String): PrintText {
        val protectedLiterals = protectMarkdownLiterals(text)
        val protectedText = protectedLiterals.text
        var out = stripMarkdownConstructs(protectedText, depth = 0)
        // Strong ends at the next `**` (reader `parseInlines`),
        // so single stars inside are content — nested emphasis
        // (`**a *b* c**`, stripped by the `*` pass below) or a
        // multiplication sign (`**2 * 3**`). The old `[^*]+`
        // content could not cross a single star and printed
        // those as `*a b c` / `2  3` with stray markers.
        out = out.replace(
            Regex("""\*\*((?:[^*]|\*(?!\*))+)\*\*"""),
            "$1",
        )
        // Underscore emphasis/strong only at word boundaries, as
        // in the reader (`feature/reader` Markdown.kt): the old
        // boundary-free patterns paired up intraword underscores
        // and printed `snake_case_name` as `snakecasename`,
        // `$x_1 + y_2$` as `$x1 + y2$`, and a two-blank prompt
        // (`___ and ___`) with both blanks gone. An underscore
        // flanked by word characters inside the span is content
        // (`_a_b_` emphasises `a_b`), and a run of three or more
        // underscores hugging no text is a fill-in blank, never
        // a marker: the boundary lookarounds exclude `_` itself,
        // and the triple pattern requires its content to hug
        // the markers, so `___bold___` still strips while
        // `___ and ___` stays literal.
        out = out.replace(
            Regex(
                """(?<![\p{L}\p{N}_])___""" +
                    """([^\s_](?:[^_]|(?<=[\p{L}\p{N}])_(?=[\p{L}\p{N}]))*?[^\s_]|[^\s_])""" +
                    """___(?![\p{L}\p{N}_])""",
            ),
            "$1",
        )
        out = out.replace(
            Regex(
                """(?<![\p{L}\p{N}_])__""" +
                    """((?:[^_]|(?<=[\p{L}\p{N}])_(?=[\p{L}\p{N}]))+)""" +
                    """__(?![\p{L}\p{N}_])""",
            ),
            "$1",
        )
        out = out.replace(Regex("""\*([^*]+)\*"""), "$1")
        out = out.replace(
            Regex(
                """(?<![\p{L}\p{N}_])_""" +
                    """((?:[^_]|(?<=[\p{L}\p{N}])_(?=[\p{L}\p{N}]))+)""" +
                    """_(?![\p{L}\p{N}_])""",
            ),
            "$1",
        )
        // Strikethrough likewise ends at the next `~~`; a
        // single `~` inside (`~~a ~b~~`) is content.
        out = out.replace(
            Regex("""~~((?:[^~]|~(?![~]))+)~~"""),
            "$1",
        )
        out = out.replace(Regex("""`([^`]+)`"""), "$1")
        out = out.replace(Regex("""^#{1,6}\s+""", RegexOption.MULTILINE), "")
        // Restore the protected literals as runs: a code-span
        // placeholder becomes a mono run, escapes and math
        // spans fold back into the plain text around them.
        val runs = mutableListOf<PrintTextRun>()
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) {
                runs += PrintTextRun(plain.toString())
                plain.clear()
            }
        }
        for (char in out) {
            val literal = protectedLiterals.literalOf[char]
            when {
                literal == null -> plain.append(char)
                char in protectedLiterals.codePlaceholders -> {
                    flushPlain()
                    runs += PrintTextRun(literal, code = true)
                }
                else -> plain.append(literal)
            }
        }
        flushPlain()
        return PrintText.of(runs).trim()
    }

    /** Characters a backslash can escape, the reader's set
     * (`feature/reader` Markdown.kt `parseInlines`). Letters
     * are absent on purpose: `\frac` is LaTeX, not an escape. */
    private const val ESCAPABLE_CHARS = "\\`*_{}[]()#+-.!|>\$"

    /**
     * [text] with its literal parts swapped for private-use
     * placeholders, plus the placeholder -> literal map (and
     * which placeholders are code spans) to restore runs from
     * the stripped result: every `\X` escape (X in
     * [ESCAPABLE_CHARS]) becomes one placeholder, and every
     * code span / math span becomes one placeholder for its
     * whole content (code without its backticks, math with
     * its `$` delimiters, as print keeps LaTeX source).
     * Placeholders are inert for every later pass — construct
     * scan, emphasis / code / heading patterns — so an
     * escaped character can neither open nor close markup,
     * and escapes or markup inside code / math stay literal,
     * matching the reader: `` `\*` `` prints `\*` and
     * `$\{1, 2\}$` keeps its LaTeX source. A `$` only opens
     * math under the reader's rules (see [mathSpanEnd]), so
     * currency (`$5 … $10`) never swallows an escape.
     *
     * Placeholder code points are chosen absent from [text],
     * so authored content can never collide with one; text
     * so saturated with private-use characters that none is
     * free (never in practice) falls back to unprotected
     * stripping rather than corrupting a character. Total on
     * malformed input: a trailing or non-escapable backslash
     * and an unclosed backtick / dollar are copied through
     * untouched.
     */
    private data class ProtectedLiterals(
        val text: String,
        val literalOf: Map<Char, String>,
        val codePlaceholders: Set<Char>,
    )

    private fun protectMarkdownLiterals(
        text: String,
    ): ProtectedLiterals {
        if (text.none { it == '\\' || it == '`' || it == '$' }) {
            return ProtectedLiterals(text, emptyMap(), emptySet())
        }
        val usedPrivateUse = mutableSetOf<Char>()
        for (char in text) {
            if (char in '\uE000'..'\uF8FF') usedPrivateUse += char
        }
        var base = 0xE000
        while (base + ESCAPABLE_CHARS.length <= 0xF900 &&
            (0 until ESCAPABLE_CHARS.length).any {
                (base + it).toChar() in usedPrivateUse
            }
        ) {
            base += ESCAPABLE_CHARS.length
        }
        if (base + ESCAPABLE_CHARS.length > 0xF900) {
            return ProtectedLiterals(text, emptyMap(), emptySet())
        }
        val placeholderOf = ESCAPABLE_CHARS.withIndex()
            .associate { (index, char) ->
                char to (base + index).toChar()
            }
        val literalOf = placeholderOf.entries
            .associateTo(mutableMapOf<Char, String>()) {
                (char, placeholder) ->
                placeholder to char.toString()
            }
        val codePlaceholders = mutableSetOf<Char>()
        var nextSpanPlaceholder = base + ESCAPABLE_CHARS.length
        fun spanPlaceholder(literal: String, code: Boolean): Char? {
            while (nextSpanPlaceholder <= 0xF8FF &&
                nextSpanPlaceholder.toChar() in usedPrivateUse
            ) {
                nextSpanPlaceholder++
            }
            if (nextSpanPlaceholder > 0xF8FF) return null
            val placeholder = nextSpanPlaceholder.toChar()
            nextSpanPlaceholder++
            literalOf[placeholder] = literal
            if (code) codePlaceholders += placeholder
            return placeholder
        }
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val char = text[i]
            when {
                char == '\\' && i + 1 < text.length &&
                    text[i + 1] in placeholderOf -> {
                    out.append(placeholderOf.getValue(text[i + 1]))
                    i += 2
                }
                char == '`' -> {
                    // Reader code span: a run of ticks opens,
                    // the same run closes, content is trimmed
                    // (``a `b` c`` is one span, `` ` `` is a
                    // literal backtick). An unclosed run is
                    // literal text, as in the reader.
                    var ticks = 0
                    while (i + ticks < text.length &&
                        text[i + ticks] == '`'
                    ) {
                        ticks++
                    }
                    val fence = "`".repeat(ticks)
                    val end = text.indexOf(fence, i + ticks)
                    val placeholder = if (end >= 0) {
                        spanPlaceholder(
                            // Verbatim, tabs expanded as a
                            // fenced listing prints them.
                            text.substring(i + ticks, end)
                                .trim()
                                .replace("\t", "    "),
                            code = true,
                        )
                    } else {
                        null
                    }
                    if (placeholder != null) {
                        out.append(placeholder)
                        i = end + ticks
                    } else if (end < 0) {
                        out.append(fence)
                        i += ticks
                    } else {
                        out.append(char)
                        i++
                    }
                }
                char == '$' -> {
                    val end = mathSpanEnd(text, i)
                    val placeholder = end?.let {
                        spanPlaceholder(text.substring(i, it), code = false)
                    }
                    if (placeholder != null && end != null) {
                        out.append(placeholder)
                        i = end
                    } else {
                        out.append(char)
                        i++
                    }
                }
                else -> {
                    out.append(char)
                    i++
                }
            }
        }
        return ProtectedLiterals(
            out.toString(), literalOf, codePlaceholders,
        )
    }

    /**
     * Exclusive end of the math span opening at [start], or
     * null when the `$` there is literal text. Reader rules
     * (`feature/reader` Markdown.kt): `$$…$$` display math,
     * and inline `$…$` whose content is non-empty, does not
     * start or end with whitespace and holds no newline —
     * so `$5 and $10` is currency, not math.
     */
    private fun mathSpanEnd(text: String, start: Int): Int? {
        if (text.startsWith("$$", start)) {
            val end = text.indexOf("$$", start + 2)
            if (end < 0 || end == start + 2) return null
            return end + 2
        }
        val end = text.indexOf('$', start + 1)
        if (end < 0) return null
        val latex = text.substring(start + 1, end)
        if (latex.isEmpty() || latex.first().isWhitespace() ||
            latex.last().isWhitespace() || '\n' in latex
        ) {
            return null
        }
        return end + 1
    }

    /**
     * Images and links in [text] replaced by their label text:
     * images first, then links, as the legacy regex passes did,
     * so `[![alt](img.png)](url)` still reduces to `alt`. A
     * label that itself contains a construct
     * (`[see [docs](url)](outer)`) is reduced the same way,
     * bounded by [MAX_NESTED_LABEL_DEPTH] so pathological
     * nesting cannot recurse without limit.
     */
    private fun stripMarkdownConstructs(text: String, depth: Int): String {
        fun labelText(label: String): String =
            if (depth >= MAX_NESTED_LABEL_DEPTH) {
                label
            } else {
                stripMarkdownConstructs(label, depth + 1)
            }
        val withoutImages = replaceMarkdownConstructs(
            text,
            image = true,
            labelText = ::labelText,
        )
        return replaceMarkdownConstructs(
            withoutImages,
            image = false,
            labelText = ::labelText,
        )
    }

    /** [text] with each construct of one kind replaced by its label. */
    private fun replaceMarkdownConstructs(
        text: String,
        image: Boolean,
        labelText: (String) -> String,
    ): String {
        val constructs = scanMarkdown(text, image = image, stripLenient = true)
        if (constructs.isEmpty()) return text
        val out = StringBuilder(text.length)
        var cursor = 0
        for (construct in constructs) {
            out.append(text.substring(cursor, construct.start))
            out.append(labelText(construct.label))
            cursor = construct.end
        }
        out.append(text.substring(cursor))
        return out.toString()
    }

    private const val MAX_NESTED_LABEL_DEPTH = 16

    private fun formatNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}
