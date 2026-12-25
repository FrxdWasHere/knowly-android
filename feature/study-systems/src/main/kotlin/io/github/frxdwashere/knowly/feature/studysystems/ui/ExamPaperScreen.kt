package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.KnowlySlider
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.domain.decodeCompoundAnswer
import io.github.frxdwashere.knowly.core.domain.decodePairAnswer
import io.github.frxdwashere.knowly.core.domain.encodeCompoundAnswer
import io.github.frxdwashere.knowly.core.domain.encodeJsonIntArray
import io.github.frxdwashere.knowly.core.domain.encodeJsonStringArray
import io.github.frxdwashere.knowly.core.domain.encodePairAnswer
import io.github.frxdwashere.knowly.core.domain.examDisplayAnswer
import io.github.frxdwashere.knowly.core.model.ASSERTION_REASON_VERDICTS
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import kotlin.math.roundToInt

/** Labels for the paper screen; English + Filipino, caller picks. */
data class ExamPaperStrings(
    val answeredOf: String = "%1\$d of %2\$d answered",
    val timeLeft: String = "%s left",
    val submit: String = "Submit exam",
    val retake: String = "Retake",
    val done: String = "Done",
    val flag: String = "Flag",
    val flagged: String = "Flagged",
    val marks: String = "[%s]",
    val yourAnswer: String = "Your answer",
    val blank: String = "Blank %d",
    val partAnswer: String = "Answer for part %s",
    val justify: String = "Justify your choice",
    val confidence: String = "How confident are you?",
    val guessing: String = "Guessing",
    val fairlySure: String = "Fairly sure",
    val certain: String = "Certain",
    val moveUp: String = "Move up",
    val undo: String = "Undo",
    val moveDown: String = "Move down",
    val tapInOrder: String = "Tap in order",
    val matchPairs: String = "Match each pair",
    val chooseLabel: String = "Choose label for %s",
    val practicalIntro: String = "Do the task, then honestly tick each step you completed.",
    val rubricIntro: String = "Marking rubric (self-mark after submitting)",
    val selfMark: String = "Self-mark: %1\$s / %2\$s",
    val selfMarked: String = "self-marked",
    val answerKey: String = "Answer key",
    val passed: String = "Passed",
    val notPassed: String = "Below the pass mark",
    val score: String = "Score",
    val trueLabel: String = "True",
    val falseLabel: String = "False",
    val reveal: String = "Reveal",
    val gotIt: String = "Got it",
    val missedIt: String = "Missed it",
    val assertion: String = "Assertion (A): %s",
    val reason: String = "Reason (R): %s",
    val reviewStale: String =
        "This paper changed since you submitted, so self-marks can no longer be saved against it. Your answers are kept — retake to sit the current paper.",
    /** True only for [Filipino]; picks the registry type-label language. */
    val filipino: Boolean = false,
) {
    companion object {
        val English = ExamPaperStrings()
        val Filipino = ExamPaperStrings(
            filipino = true,
            answeredOf = "%1\$d sa %2\$d ang nasagutan",
            timeLeft = "%s ang natitira",
            submit = "I-submit ang exam",
            retake = "Ulitin",
            done = "Tapos",
            flag = "I-flag",
            flagged = "Naka-flag",
            yourAnswer = "Ang sagot mo",
            blank = "Patlang %d",
            partAnswer = "Sagot sa bahaging %s",
            justify = "Ipaliwanag ang pinili mo",
            confidence = "Gaano ka kasigurado?",
            guessing = "Nanghuhula",
            fairlySure = "Medyo sigurado",
            certain = "Sigurado",
            moveUp = "Itaas",
            undo = "Bawiin",
            moveDown = "Ibaba",
            tapInOrder = "Pindutin ayon sa pagkakasunod",
            matchPairs = "Itugma ang bawat pares",
            chooseLabel = "Pumili ng label para sa %s",
            practicalIntro = "Gawin ang gawain, tapos tapat na lagyan ng tsek ang bawat hakbang na natapos mo.",
            rubricIntro = "Rubric sa pagmamarka (i-self-mark pagkatapos mag-submit)",
            selfMark = "Self-mark: %1\$s / %2\$s",
            selfMarked = "self-marked",
            answerKey = "Susi sa sagot",
            passed = "Pasado",
            notPassed = "Hindi umabot sa passing score",
            score = "Iskor",
            trueLabel = "Tama",
            falseLabel = "Mali",
            reveal = "Ipakita",
            gotIt = "Nakuha ko",
            missedIt = "Hindi ko nakuha",
            reviewStale = "Nagbago ang papel mula nang mag-submit ka, kaya hindi na mai-save ang self-marks laban dito. Nakatago ang mga sagot mo — ulitin para sagutan ang kasalukuyang papel.",
        )
    }
}

private fun formatMarks(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) + 999) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/**
 * Simulated exam paper (web `/exams/$examId`): header, instructions,
 * sections with stimulus, numbered items with marks, clickable answer
 * spaces for all 29 question types, optional timer with auto-submit,
 * submit → marking with partial credit, answer key/review and rubric
 * self-mark sliders, retake with reshuffled answers.
 *
 * Stateless: the parent owns [ExamSittingState], a 1s tick, and
 * persistence of the submitted attempt. The tick arrives as
 * [nowMsProvider], a deferred read: only the countdown text and
 * the expiry effect invoke it, so a tick recomposes those two
 * leaf composables instead of the whole paper (header, sections,
 * and every visible question item via fresh parent lambdas).
 */
@Composable
fun ExamPaperScreen(
    state: ExamSittingState,
    nowMsProvider: () -> Long,
    onAnswer: (questionId: String, given: String) -> Unit,
    onFlag: (questionId: String) -> Unit,
    onSubmit: () -> Unit,
    onSelfMark: (questionId: String, fraction: Double) -> Unit,
    onRetake: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    strings: ExamPaperStrings = ExamPaperStrings.English,
) {
    val exam = state.exam
    val submitted = state.submitted
    ExamExpiryEffect(state, nowMsProvider, onSubmit)
    val numbers = remember(exam) {
        exam.questions.mapIndexed { index, q -> q.id to index + 1 }.toMap()
    }
    // Presentation shuffles are pure in (exam, seed); holding one
    // stable state for them keeps their memo cache alive across
    // answer copies (state.copy() reset it, reshuffling every
    // visible question on every keystroke) and across timer ticks.
    val presentation = remember(exam, state.seed) {
        ExamSittingState(exam = exam, seed = state.seed, startedAt = 0L)
    }
    // Attempt lookup by id, not a linear scan per visible item.
    val attemptItems = remember(submitted) {
        submitted?.items?.associateBy { it.questionId }.orEmpty()
    }
    // Answered count only moves when answers do, not on timer ticks.
    val answeredCount = remember(state.answers, exam) { state.answeredCount }
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
    LazyColumn(
        modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(
            start = KnowlySpacing.GutterCompact,
            end = KnowlySpacing.GutterCompact,
            top = KnowlySpacing.Lg,
            bottom = KnowlySpacing.Xxxl,
        ),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
    ) {
        item(contentType = "header") {
            KnowlyPageHeader(title = exam.title, eyebrow = exam.subject)
            if (exam.instructions.isNotBlank()) {
                Text(exam.instructions, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(KnowlySpacing.Md))
            }
            ExamPaperStatusText(
                state = state,
                answeredCount = answeredCount,
                totalCount = exam.questions.size,
                strings = strings,
                nowMsProvider = nowMsProvider,
            )
            if (state.reviewStale) {
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Text(
                    strings.reviewStale,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (submitted != null) {
            item(contentType = "result") {
                KnowlyCard(
                    contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                    ) {
                        KnowlyKpi(
                            "${formatMarks(submitted.score)} / ${formatMarks(submitted.total)}",
                            strings.score,
                        )
                        KnowlyKpi("${submitted.percentage.roundToInt()}%", strings.score)
                    }
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlyChip(if (submitted.passed) strings.passed else strings.notPassed)
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        KnowlyButton(text = strings.retake, onClick = onRetake)
                        KnowlyButton(
                            text = strings.done,
                            variant = KnowlyButtonVariant.Outline,
                            onClick = onDone,
                        )
                    }
                }
            }
        }
        exam.sections.forEach { section ->
            item(key = "section-${section.id}", contentType = "section") {
                Column {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    Text(
                        section.title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    section.instructions?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    section.stimulus?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        StimulusText(it)
                    }
                }
            }
            itemsIndexed(
                section.questions,
                key = { _, q -> q.id },
                contentType = { _, q -> q.type },
            ) { _, question ->
                ExamPaperQuestionItem(
                    question = question,
                    itemNumber = numbers[question.id] ?: 0,
                    presentation = presentation,
                    value = state.answers[question.id] ?: "",
                    flagged = question.id in state.flagged,
                    submitted = submitted != null,
                    attemptItem = attemptItems[question.id],
                    selfMarkFraction = state.selfMarks[question.id] ?: 0.0,
                    reviewStale = state.reviewStale,
                    strings = strings,
                    onAnswer = onAnswer,
                    onFlag = onFlag,
                    onSelfMark = onSelfMark,
                )
            }
        }
    }
    if (submitted == null) {
        // Submit pinned clear of the navigation bar / keyboard —
        // never buried under the last question.
        val palette = LocalKnowlyPalette.current
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .background(palette.background)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(palette.border),
            )
            Column(
                modifier = Modifier.padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Sm,
                    bottom = KnowlySpacing.Md,
                ),
            ) {
                KnowlyPrimaryButton(text = strings.submit, onClick = onSubmit)
            }
        }
    }
    }
}

/**
 * Timer expiry auto-submits exactly once (state flips to
 * submitted). Kept outside the LazyColumn so scrolling the header
 * off-screen cannot dispose it, and isolated as its own
 * composable so the per-second tick read invalidates only this
 * effect host — no UI, no paper recomposition. Untimed/submitted
 * papers never read the tick at all.
 */
@Composable
private fun ExamExpiryEffect(
    state: ExamSittingState,
    nowMsProvider: () -> Long,
    onSubmit: () -> Unit,
) {
    val submitted = state.submitted
    if (submitted != null || state.exam.timeLimitMinutes == null) return
    val nowMs = nowMsProvider()
    LaunchedEffect(nowMs, submitted) {
        if (state.isExpired(nowMs)) onSubmit()
    }
}

/**
 * Answered count + countdown line, as two Texts in a FlowRow.
 *
 * They must not share one Text: the answered count is a polite
 * live region (announced when an answer lands), but the
 * countdown changes every second, so the old single live-region
 * Text made TalkBack announce "x of y answered · m:ss left"
 * continuously over the questions. The countdown carries no
 * live region and stays readable on demand by focusing it —
 * the same rule as the reader/drill/sitting clocks.
 *
 * Only [ExamPaperCountdownText] reads the tick, so each second
 * recomposes that one Text instead of the whole status line
 * (or, as before, the header item). Untimed/submitted papers
 * render the answered count without subscribing to the tick.
 * FlowRow so the two parts wrap at 200% text instead of
 * squeezing onto one line.
 */
@Composable
private fun ExamPaperStatusText(
    state: ExamSittingState,
    answeredCount: Int,
    totalCount: Int,
    strings: ExamPaperStrings,
    nowMsProvider: () -> Long,
) {
    val timed = state.submitted == null &&
        state.exam.timeLimitMinutes != null
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
    ) {
        Text(
            strings.answeredOf.format(answeredCount, totalCount),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
            },
        )
        if (timed) {
            Text(
                "·",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clearAndSetSemantics { },
            )
            ExamPaperCountdownText(state, strings, nowMsProvider)
        }
    }
}

/** Countdown half of the status line; the only tick reader here. */
@Composable
private fun ExamPaperCountdownText(
    state: ExamSittingState,
    strings: ExamPaperStrings,
    nowMsProvider: () -> Long,
) {
    val remaining = state.remainingMs(nowMsProvider()) ?: return
    Text(
        strings.timeLeft.format(formatClock(remaining)),
        style = MaterialTheme.typography.labelMedium,
        // No liveRegion: see ExamPaperStatusText.
    )
}

/**
 * One paper item, extracted as its own composable with narrow
 * params: inline in the LazyColumn it recomposed on every 1s timer
 * tick and on every answer to any other question (whole-state
 * param). Now an item only recomposes when its own value/flag/
 * attempt/self-mark changes.
 */
@Composable
private fun ExamPaperQuestionItem(
    question: ExamQuestion,
    itemNumber: Int,
    presentation: ExamSittingState,
    value: String,
    flagged: Boolean,
    submitted: Boolean,
    attemptItem: ExamAttemptItem?,
    selfMarkFraction: Double,
    reviewStale: Boolean,
    strings: ExamPaperStrings,
    onAnswer: (questionId: String, given: String) -> Unit,
    onFlag: (questionId: String) -> Unit,
    onSelfMark: (questionId: String, fraction: Double) -> Unit,
) {
    KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            KnowlyEyebrow(
                "$itemNumber. " +
                    "${QuestionTypeRegistry.of(question.type).label(strings.filipino)} · " +
                    strings.marks.format(formatMarks(question.points)),
                modifier = Modifier.weight(1f),
            )
            if (!submitted) {
                KnowlyChip(
                    text = if (flagged) strings.flagged else strings.flag,
                    selected = flagged,
                    onClick = { onFlag(question.id) },
                )
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        Text(question.question, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(KnowlySpacing.Lg))
        ExamQuestionInput(
            state = presentation,
            question = question,
            value = value,
            enabled = !submitted,
            revealed = submitted,
            strings = strings,
            onChange = { given -> onAnswer(question.id, given) },
        )
        if (submitted && attemptItem != null) {
            Spacer(Modifier.height(KnowlySpacing.Lg))
            Text(
                "${formatMarks(attemptItem.earned)} / " +
                    "${formatMarks(attemptItem.possible)}" +
                    if (attemptItem.selfMarked) " (${strings.selfMarked})" else "",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            )
            Spacer(Modifier.height(KnowlySpacing.Xxs))
            KnowlyEyebrow(strings.answerKey)
            Text(
                examDisplayAnswer(question),
                style = MaterialTheme.typography.bodyMedium,
            )
            question.explanation?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(KnowlySpacing.Xxs))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            if (question.type == ExamQuestionType.SHORT_RESPONSE ||
                question.type == ExamQuestionType.ESSAY
            ) {
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Text(
                    strings.selfMark.format(
                        formatMarks(selfMarkFraction * question.points),
                        formatMarks(question.points),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                )
                KnowlySlider(
                    value = selfMarkFraction.toFloat(),
                    onValueChange = { onSelfMark(question.id, it.toDouble()) },
                    valueRange = 0f..1f,
                    // 5% steps: a continuous slider re-graded the
                    // whole paper on every movement event.
                    steps = 19,
                    enabled = !reviewStale,
                    modifier = Modifier.semantics {
                        contentDescription = strings.selfMark.format(
                            formatMarks(
                                selfMarkFraction * question.points,
                            ),
                            formatMarks(question.points),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun StimulusText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
internal fun Stimulus(question: ExamQuestion) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        question.diagram?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { contentDescription = it },
            )
        }
        question.stimulus?.takeIf { it.isNotBlank() }?.let { StimulusText(it) }
        question.stimulusTable?.let { table ->
            Column {
                if (table.columns.isNotEmpty()) {
                    Text(
                        table.columns.joinToString("  |  "),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                table.rows.forEach { row ->
                    Text(row.joinToString("  |  "), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        question.stimulusChart?.let { chart ->
            val max = maxOf(chart.values.maxOrNull() ?: 1.0, 1.0)
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                chart.labels.forEachIndexed { i, label ->
                    val value = chart.values.getOrNull(i) ?: 0.0
                    Row {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.width(96.dp),
                        )
                        Box(
                            Modifier
                                .height(16.dp)
                                .width((160 * (value / max).coerceIn(0.02, 1.0)).dp)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                        Spacer(Modifier.width(KnowlySpacing.Xs))
                        Text(
                            formatMarks(value) + (chart.unit?.let { " $it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChoiceList(
    options: List<String>,
    value: String,
    enabled: Boolean,
    revealed: Boolean,
    answer: String?,
    onChange: (String) -> Unit,
    labelFor: (String) -> String = { it },
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        options.forEach { option ->
            KnowlyOptionRow(
                text = labelFor(option),
                selected = value == option,
                enabled = enabled,
                revealedState = when {
                    !revealed || answer == null -> KnowlyOptionState.Default
                    option.trim().lowercase() == answer.trim().lowercase() ->
                        KnowlyOptionState.Correct
                    value == option -> KnowlyOptionState.Incorrect
                    else -> KnowlyOptionState.Default
                },
                onClick = { onChange(option) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExamQuestionInput(
    state: ExamSittingState,
    question: ExamQuestion,
    value: String,
    enabled: Boolean,
    revealed: Boolean,
    strings: ExamPaperStrings,
    onChange: (String) -> Unit,
) {
    val parts = if (value.isEmpty()) emptyList() else decodeCompoundAnswer(value)
    fun partAt(index: Int): String = parts.getOrNull(index) ?: ""
    fun setPart(index: Int, partValue: String, count: Int) {
        val next = MutableList(maxOf(count, parts.size)) { parts.getOrNull(it) ?: "" }
        next[index] = partValue
        onChange(encodeCompoundAnswer(next))
    }

    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        when (question.type) {
            ExamQuestionType.PASSAGE_SET, ExamQuestionType.CASE_SET,
            ExamQuestionType.SOURCE_ANALYSIS, ExamQuestionType.MULTI_PART,
            -> {
                Stimulus(question)
                question.parts.forEachIndexed { i, part ->
                    Text(
                        "(${part.label}) ${part.question} " +
                            strings.marks.format(formatMarks(part.points ?: 1.0)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (part.options.isNotEmpty()) {
                        ChoiceList(
                            options = state.presentedPartOptions(question, i),
                            value = partAt(i),
                            enabled = enabled,
                            revealed = revealed,
                            answer = part.answer,
                            onChange = { setPart(i, it, question.parts.size) },
                        )
                    } else {
                        KnowlyTextField(
                            value = partAt(i),
                            onValueChange = { setPart(i, it, question.parts.size) },
                            label = strings.partAnswer.format(part.label),
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            ExamQuestionType.CLOZE_PASSAGE -> {
                val source = question.stimulus ?: question.question
                val segments = source.split("___")
                segments.forEachIndexed { i, segment ->
                    if (segment.isNotBlank()) StimulusText(segment.trim())
                    if (i < segments.size - 1) {
                        KnowlyTextField(
                            value = partAt(i),
                            onValueChange = { setPart(i, it, question.blanks.size) },
                            label = strings.blank.format(i + 1),
                            enabled = enabled,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            ExamQuestionType.TABLE_INTERPRETATION, ExamQuestionType.CHART_READING,
            ExamQuestionType.ERROR_SPOTTING, ExamQuestionType.MULTIPLE_CHOICE,
            -> {
                Stimulus(question)
                ChoiceList(
                    options = state.presentedOptions(question),
                    value = value,
                    enabled = enabled,
                    revealed = revealed,
                    answer = question.answer,
                    onChange = onChange,
                )
            }
            ExamQuestionType.TRUE_FALSE -> ChoiceList(
                options = listOf("true", "false"),
                value = value,
                enabled = enabled,
                revealed = revealed,
                answer = question.answer,
                onChange = onChange,
                labelFor = {
                    if (it == "true") strings.trueLabel else strings.falseLabel
                },
            )
            ExamQuestionType.ASSERTION_REASON -> {
                question.assertion?.let {
                    Text(strings.assertion.format(it), style = MaterialTheme.typography.bodyLarge)
                }
                question.reason?.let {
                    Text(strings.reason.format(it), style = MaterialTheme.typography.bodyLarge)
                }
                ChoiceList(
                    options = ASSERTION_REASON_VERDICTS,
                    value = value,
                    enabled = enabled,
                    revealed = revealed,
                    answer = question.answer,
                    onChange = onChange,
                )
            }
            ExamQuestionType.COMPUTATION -> {
                Stimulus(question)
                Row {
                    KnowlyTextField(
                        value = value,
                        onValueChange = onChange,
                        label = strings.yourAnswer,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    )
                    question.numeric?.unit?.let {
                        Spacer(Modifier.width(KnowlySpacing.Xs))
                        Text(it, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            ExamQuestionType.SENTENCE_CORRECTION, ExamQuestionType.SHORT_RESPONSE,
            ExamQuestionType.ESSAY, ExamQuestionType.SHORT_ANSWER,
            ExamQuestionType.FILL_BLANK,
            -> {
                Stimulus(question)
                KnowlyTextField(
                    value = value,
                    onValueChange = onChange,
                    label = strings.yourAnswer,
                    enabled = enabled,
                    singleLine = question.type == ExamQuestionType.FILL_BLANK ||
                        question.type == ExamQuestionType.SHORT_ANSWER,
                    minLines = when (question.type) {
                        ExamQuestionType.ESSAY -> 8
                        ExamQuestionType.SHORT_RESPONSE -> 4
                        ExamQuestionType.SENTENCE_CORRECTION -> 2
                        else -> 1
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (question.rubric.isNotEmpty()) {
                    Text(strings.rubricIntro, style = MaterialTheme.typography.titleSmall)
                    question.rubric.forEach { criterion ->
                        Text(
                            "• ${criterion.criterion} " +
                                strings.marks.format(formatMarks(criterion.points)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            ExamQuestionType.FLASHCARD -> {
                var shown by remember(question.id, state.seed) { mutableStateOf(revealed) }
                if (!shown) {
                    KnowlyButton(
                        text = strings.reveal,
                        enabled = enabled,
                        onClick = { shown = true },
                    )
                } else {
                    Text(
                        question.answer,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        KnowlyChip(
                            text = strings.gotIt,
                            selected = value == "got-it",
                            enabled = enabled,
                            onClick = { onChange("got-it") },
                        )
                        KnowlyChip(
                            text = strings.missedIt,
                            selected = value == "missed-it",
                            enabled = enabled,
                            onClick = { onChange("missed-it") },
                        )
                    }
                }
            }
            ExamQuestionType.MULTIPLE_SELECT -> {
                val selected = parseJsonStrings(value).toSet()
                state.presentedOptions(question).forEach { option ->
                    KnowlyOptionRow(
                        text = option,
                        selected = option in selected,
                        enabled = enabled,
                        checkbox = true,
                        revealedState = when {
                            !revealed -> KnowlyOptionState.Default
                            option in question.correctOptions -> KnowlyOptionState.Correct
                            option in selected -> KnowlyOptionState.Incorrect
                            else -> KnowlyOptionState.Default
                        },
                        onClick = {
                            val next = if (option in selected) {
                                selected - option
                            } else {
                                selected + option
                            }
                            onChange(encodeJsonStringArray(next.toList()))
                        },
                    )
                }
            }
            ExamQuestionType.ORDERING -> {
                Text(strings.tapInOrder, style = MaterialTheme.typography.labelMedium)
                val sequence = parts.filter { it.isNotEmpty() }
                state.presentedItems(question).forEach { item ->
                    val position = sequence.indexOf(item)
                    KnowlyOptionRow(
                        text = if (position >= 0) "${position + 1}. $item" else item,
                        selected = position >= 0,
                        enabled = enabled,
                        onClick = {
                            val next = if (position >= 0) sequence - item else sequence + item
                            onChange(encodeCompoundAnswer(next))
                        },
                    )
                }
            }
            ExamQuestionType.RANKING -> {
                Stimulus(question)
                val initial = state.presentedItems(question)
                val order = if (parts.size == question.items.size &&
                    parts.sorted() == question.items.sorted()
                ) {
                    parts
                } else {
                    initial
                }
                order.forEachIndexed { i, item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                        Text(
                            "${i + 1}. $item",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        KnowlyChip(
                            text = strings.moveUp,
                            enabled = enabled && i > 0,
                            onClick = {
                                val next = order.toMutableList()
                                next[i] = next[i - 1]
                                next[i - 1] = item
                                onChange(encodeCompoundAnswer(next))
                            },
                        )
                        KnowlyChip(
                            text = strings.moveDown,
                            enabled = enabled && i < order.size - 1,
                            onClick = {
                                val next = order.toMutableList()
                                next[i] = next[i + 1]
                                next[i + 1] = item
                                onChange(encodeCompoundAnswer(next))
                            },
                        )
                    }
                }
            }
            ExamQuestionType.MATCHING -> {
                Text(strings.matchPairs, style = MaterialTheme.typography.labelMedium)
                val (lefts, rights) = state.presentedMatching(question)
                val chosen = decodePairAnswer(value)
                var pendingLeft by remember(question.id, state.seed) {
                    mutableStateOf<String?>(null)
                }
                lefts.forEach { left ->
                    val matched = chosen.firstOrNull { it.left == left }
                    KnowlyOptionRow(
                        text = if (matched != null) "$left → ${matched.right}" else left,
                        selected = pendingLeft == left || matched != null,
                        enabled = enabled,
                        revealedState = when {
                            !revealed || matched == null -> KnowlyOptionState.Default
                            question.pairs.any { it.left == left && it.right == matched.right } ->
                                KnowlyOptionState.Correct
                            else -> KnowlyOptionState.Incorrect
                        },
                        onClick = {
                            if (matched != null) {
                                onChange(encodePairAnswer(chosen - matched))
                            } else {
                                pendingLeft = left
                            }
                        },
                    )
                }
                FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                    rights.filter { right -> chosen.none { it.right == right } }
                        .forEach { right ->
                            KnowlyChip(
                                text = right,
                                enabled = enabled && pendingLeft != null,
                                onClick = {
                                    val left = pendingLeft ?: return@KnowlyChip
                                    pendingLeft = null
                                    onChange(
                                        encodePairAnswer(chosen + MatchPair(left, right)),
                                    )
                                },
                            )
                        }
                }
            }
            ExamQuestionType.DIAGRAM_LABELLING -> {
                Stimulus(question)
                val labels = state.presentedDiagramLabels(question)
                val chosen = decodePairAnswer(value).associate { it.left to it.right }
                question.pairs.forEach { pair ->
                    Text(pair.left, style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        labels.forEach { label ->
                            KnowlyChip(
                                text = label,
                                selected = chosen[pair.left] == label,
                                enabled = enabled,
                                onClick = {
                                    val next = chosen + (pair.left to label)
                                    onChange(
                                        encodePairAnswer(
                                            next.map { MatchPair(it.key, it.value) },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    // Accessible name for the label group.
                    Spacer(
                        Modifier.height(0.dp).semantics {
                            contentDescription = strings.chooseLabel.format(pair.left)
                        },
                    )
                }
            }
            ExamQuestionType.WORD_BANK -> {
                val sequence = parts.filter { it.isNotEmpty() }
                if (sequence.isNotEmpty()) {
                    Text(
                        sequence.joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                val pool = state.presentedWordBank(question)
                FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                    pool.forEach { word ->
                        val used = sequence.count { it == word }
                        val available = pool.count { it == word }
                        KnowlyChip(
                            text = word,
                            selected = used > 0,
                            enabled = enabled && used < available &&
                                sequence.size < question.blanks.size,
                            onClick = {
                                onChange(encodeCompoundAnswer(sequence + word))
                            },
                        )
                    }
                }
                if (sequence.isNotEmpty() && enabled) {
                    KnowlyButton(
                        text = strings.undo,
                        variant = KnowlyButtonVariant.Ghost,
                        onClick = {
                            onChange(encodeCompoundAnswer(sequence.dropLast(1)))
                        },
                    )
                }
            }
            ExamQuestionType.ODD_ONE_OUT -> {
                Stimulus(question)
                ChoiceList(
                    options = state.presentedOptions(question),
                    value = partAt(0),
                    enabled = enabled,
                    revealed = revealed,
                    answer = question.answer,
                    onChange = { setPart(0, it, 2) },
                )
                KnowlyTextField(
                    value = partAt(1),
                    onValueChange = { setPart(1, it, 2) },
                    label = strings.justify,
                    enabled = enabled,
                    singleLine = false,
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ExamQuestionType.TWO_TIER -> {
                Stimulus(question)
                ChoiceList(
                    options = state.presentedOptions(question),
                    value = partAt(0),
                    enabled = enabled,
                    revealed = revealed,
                    answer = question.answer,
                    onChange = { setPart(0, it, 2) },
                )
                question.tier2?.let { tier2 ->
                    Text(tier2.question, style = MaterialTheme.typography.bodyLarge)
                    ChoiceList(
                        options = state.presentedTier2Options(question),
                        value = partAt(1),
                        enabled = enabled,
                        revealed = revealed,
                        answer = tier2.answer,
                        onChange = { setPart(1, it, 2) },
                    )
                }
            }
            ExamQuestionType.CONFIDENCE_MC -> {
                Stimulus(question)
                ChoiceList(
                    options = state.presentedOptions(question),
                    value = partAt(0),
                    enabled = enabled,
                    revealed = revealed,
                    answer = question.answer,
                    onChange = { choice ->
                        onChange(
                            encodeCompoundAnswer(
                                listOf(choice, partAt(1).ifEmpty { "2" }),
                            ),
                        )
                    },
                )
                Text(strings.confidence, style = MaterialTheme.typography.titleSmall)
                FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                    listOf(
                        "1" to strings.guessing,
                        "2" to strings.fairlySure,
                        "3" to strings.certain,
                    ).forEach { (level, label) ->
                        KnowlyChip(
                            text = label,
                            selected = partAt(1).ifEmpty { "2" } == level,
                            enabled = enabled,
                            onClick = { setPart(1, level, 2) },
                        )
                    }
                }
            }
            ExamQuestionType.GRID_SELECTION -> {
                Stimulus(question)
                val grid = question.grid
                if (grid != null) {
                    val selected = parseJsonStrings(value).toSet()
                    // Header row of column labels.
                    Text(
                        grid.columns.joinToString("  |  "),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    grid.rows.forEach { row ->
                        Text(row, style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                            grid.columns.forEach { column ->
                                val cell = grid.cell(row, column)
                                KnowlyChip(
                                    text = column,
                                    selected = cell in selected,
                                    enabled = enabled,
                                    onClick = {
                                        val next = if (cell in selected) {
                                            selected - cell
                                        } else {
                                            selected + cell
                                        }
                                        onChange(encodeJsonStringArray(next.toList()))
                                    },
                                )
                            }
                        }
                    }
                }
            }
            ExamQuestionType.PRACTICAL_TASK -> {
                Stimulus(question)
                Text(strings.practicalIntro, style = MaterialTheme.typography.bodyMedium)
                val checked = parseJsonInts(value).toSet()
                question.checklist.forEachIndexed { i, step ->
                    KnowlyOptionRow(
                        text = "${step.step} " +
                            strings.marks.format(formatMarks(step.points)),
                        selected = i in checked,
                        enabled = enabled,
                        checkbox = true,
                        onClick = {
                            val next = if (i in checked) checked - i else checked + i
                            onChange(encodeJsonIntArray(next.sorted()))
                        },
                    )
                }
            }
        }
    }
}

/** Stored JSON string-array response (multiple-select / grid). */
private fun parseJsonStrings(value: String): List<String> {
    if (value.isBlank()) return emptyList()
    val out = mutableListOf<String>()
    var i = 0
    while (i < value.length) {
        if (value[i] == '"') {
            i++
            val sb = StringBuilder()
            while (i < value.length && value[i] != '"') {
                if (value[i] == '\\' && i + 1 < value.length) {
                    i++
                    when (value[i]) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 < value.length) {
                                value.substring(i + 1, i + 5).toIntOrNull(16)
                                    ?.let { sb.append(it.toChar()) }
                                i += 4
                            }
                        }
                        else -> sb.append(value[i])
                    }
                    i++
                } else {
                    sb.append(value[i])
                    i++
                }
            }
            i++
            out += sb.toString()
        } else {
            i++
        }
    }
    return out
}

private fun parseJsonInts(value: String): List<Int> =
    Regex("-?\\d+").findAll(value).map { it.value.toInt() }.toList()


/**
 * Public single-question input for hosts outside a Proper Exam paper
 * (e.g. a course assessment sitting its preserved exam-grade pool
 * directly). Same 29-type input, presentation shuffle and serialised
 * answer strings as the paper; the host owns the answer value and
 * grading. [seed] must stay stable for one sitting so options do not
 * reshuffle between recompositions.
 */
@Composable
fun ExamQuestionAnswerInput(
    question: ExamQuestion,
    seed: Int,
    value: String,
    enabled: Boolean,
    revealed: Boolean,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    strings: ExamPaperStrings = ExamPaperStrings.English,
) {
    val state = remember(question, seed) {
        ExamSittingState(
            exam = Exam(
                id = "assessment:${question.id}",
                title = question.question,
                sections = listOf(
                    ExamSection(
                        id = "assessment",
                        title = "Assessment",
                        questions = listOf(question),
                    ),
                ),
            ),
            seed = seed,
            startedAt = 0L,
        )
    }
    // Ranking displays the presented order as the current answer, so
    // a blank value would silently grade the displayed order as no
    // answer. Materialise it once the question is answerable.
    LaunchedEffect(question.id, seed, enabled) {
        if (enabled && !revealed &&
            question.type == ExamQuestionType.RANKING &&
            value.isBlank() && question.items.isNotEmpty()
        ) {
            onChange(encodeCompoundAnswer(state.presentedItems(question)))
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        ExamQuestionInput(
            state = state,
            question = question,
            value = value,
            enabled = enabled,
            revealed = revealed,
            strings = strings,
            onChange = onChange,
        )
    }
}
