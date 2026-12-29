package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.StructuredLibraryState
import io.github.frxdwashere.knowly.feature.create.AchievementInputs
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import io.github.frxdwashere.knowly.feature.create.CourseGradeInput
import io.github.frxdwashere.knowly.feature.create.CreateGateway
import io.github.frxdwashere.knowly.feature.create.DeckGradeInput
import io.github.frxdwashere.knowly.feature.create.DragLine
import io.github.frxdwashere.knowly.feature.create.SessionGrade
import io.github.frxdwashere.knowly.feature.create.buildGradebook
import io.github.frxdwashere.knowly.feature.create.buildProgressReport
import io.github.frxdwashere.knowly.feature.create.JournalEntryDraft
import io.github.frxdwashere.knowly.feature.create.JournalMood
import io.github.frxdwashere.knowly.feature.create.ProductivityStore
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.evaluateAchievements
import io.github.frxdwashere.knowly.feature.create.goalHeatLevel
import io.github.frxdwashere.knowly.feature.create.newLocalId
import io.github.frxdwashere.knowly.feature.create.summarizeStats
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlinx.coroutines.launch

/**
 * Goals / journal / achievements / stats.
 *
 * Stats and achievements are computed live from repository progress
 * (real data, no placeholders). The daily goal and journal persist
 * through [ProductivityStore] — the repository has no home for them
 * yet, which the module README flags for integration (backup should
 * carry both, as web AppState does).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProductivityScreen(
    gateway: CreateGateway,
    profile: AppProfile,
    library: LibraryState,
    structured: StructuredLibraryState,
    store: ProductivityStore,
    todayKey: String,
    recentDayKeys: List<String>,
    nowMs: () -> Long,
    onBack: () -> Unit,
) {
    val state by store.state.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var masteredDeckCount by remember { mutableStateOf<Int?>(null) }
    var sessionGrades by remember { mutableStateOf<List<SessionGrade>?>(null) }
    var courseGrades by remember {
        mutableStateOf<List<CourseGradeInput>>(emptyList())
    }
    LaunchedEffect(profile, library.decks.size) {
        masteredDeckCount = runCatching {
            gateway.masteredDeckCount(profile, library)
        }.getOrNull()
        sessionGrades = runCatching {
            gateway.sessionGrades(profile)
        }.getOrDefault(emptyList())
        courseGrades = runCatching {
            gateway.courseGradeInputs(profile, structured)
        }.getOrDefault(emptyList())
    }
    val productivity = state
    CreatePage(
        title = stringResource(R.string.cr_productivity_title),
        description = stringResource(R.string.cr_productivity_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = onBack,
    ) {
        if (productivity == null) {
            item(key = "loading") {
                Text(
                    text = stringResource(R.string.cr_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
            return@CreatePage
        }
        val stats = summarizeStats(
            progress = library.progress,
            dailyGoal = productivity.dailyGoal,
            todayKey = todayKey,
            recentDayKeys = recentDayKeys,
        )
        item(key = "goal") {
            SectionCard(title = stringResource(R.string.cr_daily_goal)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlyKpi(
                        value = "${stats.answeredToday}/${stats.dailyGoal}",
                        label = stringResource(R.string.cr_goal_today),
                        icon = KnowlyIcons.Target,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        KnowlyProgressIndicator(
                            progress = { stats.goalFraction },
                            contentDescription = stringResource(
                                R.string.cr_goal_progress_description,
                                stats.answeredToday,
                                stats.dailyGoal,
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = if (stats.goalMet) {
                                stringResource(R.string.cr_goal_met)
                            } else {
                                stringResource(
                                    R.string.cr_goal_remaining,
                                    stats.dailyGoal - stats.answeredToday,
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalKnowlyPalette.current.mutedForeground,
                        )
                    }
                }
                ChipRow(
                    options = listOf(10, 20, 30, 50).map {
                        it.toString() to stringResource(
                            R.string.cr_goal_preset, it,
                        )
                    },
                    selected = productivity.dailyGoal.toString(),
                    onSelect = { value ->
                        scope.launch {
                            store.setDailyGoal(value.toIntOrNull() ?: 20)
                        }
                    },
                    label = stringResource(R.string.cr_goal_set),
                )
                ButtonRow {
                    KnowlyButton(
                        text = stringResource(R.string.cr_goal_lower),
                        onClick = {
                            scope.launch {
                                store.setDailyGoal(productivity.dailyGoal - 5)
                            }
                        },
                        variant = KnowlyButtonVariant.Secondary,
                        size = KnowlyControlSize.Small,
                    )
                    KnowlyButton(
                        text = stringResource(R.string.cr_goal_raise),
                        onClick = {
                            scope.launch {
                                store.setDailyGoal(productivity.dailyGoal + 5)
                            }
                        },
                        variant = KnowlyButtonVariant.Secondary,
                        size = KnowlyControlSize.Small,
                    )
                }
                GoalHeatStrip(
                    days = stats.recentDays.map { it.dayKey to it.answered },
                    dailyGoal = stats.dailyGoal,
                )
            }
        }
        item(key = "stats") {
            SectionCard(title = stringResource(R.string.cr_stats)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlyKpi(
                        value = stats.level.level.toString(),
                        label = stringResource(R.string.cr_stat_level),
                        icon = KnowlyIcons.Zap,
                    )
                    KnowlyKpi(
                        value = stats.lifetimeXp.toString(),
                        label = stringResource(R.string.cr_stat_xp),
                    )
                    KnowlyKpi(
                        value = stats.streak.toString(),
                        label = stringResource(R.string.cr_stat_streak),
                        icon = KnowlyIcons.Flame,
                    )
                }
                KnowlyProgressIndicator(
                    progress = { stats.level.fraction },
                    contentDescription = stringResource(
                        R.string.cr_level_progress_description,
                        stats.level.intoLevelXp.toInt(),
                        stats.level.neededXp.toInt(),
                    ),
                )
                Text(
                    text = stringResource(
                        R.string.cr_level_progress,
                        stats.level.intoLevelXp.toInt(),
                        stats.level.neededXp.toInt(),
                        stats.level.level + 1,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlyKpi(
                        value = stats.totalAnswered.toString(),
                        label = stringResource(R.string.cr_stat_answered),
                    )
                    KnowlyKpi(
                        value = stats.accuracy?.let {
                            "${(it * 100).toInt()}%"
                        } ?: "—",
                        label = stringResource(R.string.cr_stat_accuracy),
                    )
                    KnowlyKpi(
                        value = stats.studyMinutes.toString(),
                        label = stringResource(R.string.cr_stat_minutes),
                        icon = KnowlyIcons.Clock,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    KnowlyKpi(
                        value = stats.bestCombo.toString(),
                        label = stringResource(R.string.cr_stat_best_combo),
                    )
                    KnowlyKpi(
                        value = stats.quizzesCompleted.toString(),
                        label = stringResource(R.string.cr_stat_quizzes),
                    )
                    KnowlyKpi(
                        value = stats.longestStreak.toString(),
                        label = stringResource(R.string.cr_stat_longest_streak),
                    )
                }
                Text(
                    text = stringResource(
                        R.string.cr_library_counts,
                        pluralStringResource(
                            R.plurals.cr_count_decks,
                            library.decks.size, library.decks.size,
                        ),
                        pluralStringResource(
                            R.plurals.cr_count_courses,
                            structured.courses.size, structured.courses.size,
                        ),
                        pluralStringResource(
                            R.plurals.cr_count_modules,
                            structured.modules.size, structured.modules.size,
                        ),
                        pluralStringResource(
                            R.plurals.cr_count_cheat_sheets,
                            structured.cheatSheets.size,
                            structured.cheatSheets.size,
                        ),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                if (stats.strengths.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.cr_strengths),
                        style = MaterialTheme.typography.titleSmall,
                        color = LocalKnowlyPalette.current.foreground,
                    )
                    stats.strengths.forEach { line ->
                        ConceptRow(line.concept, line.correct, line.total)
                    }
                }
                if (stats.focusAreas.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.cr_focus_areas),
                        style = MaterialTheme.typography.titleSmall,
                        color = LocalKnowlyPalette.current.foreground,
                    )
                    stats.focusAreas.forEach { line ->
                        ConceptRow(line.concept, line.correct, line.total)
                    }
                }
            }
        }
        item(key = "achievements") {
            val achievements = evaluateAchievements(
                AchievementInputs(
                    progress = library.progress,
                    deckCount = library.decks.size,
                    masteredDeckCount = masteredDeckCount,
                ),
            )
            SectionCard(
                title = stringResource(
                    R.string.cr_achievements_count,
                    achievements.count { it.earned },
                    achievements.size,
                ),
            ) {
                achievements.forEach { achievement ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement
                            .spacedBy(KnowlySpacing.Md),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = achievementName(achievement.def.id),
                                style = MaterialTheme.typography.titleSmall,
                                color = LocalKnowlyPalette.current.foreground,
                            )
                            Text(
                                text = achievementDescription(achievement.def.id),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalKnowlyPalette.current.mutedForeground,
                            )
                            val fraction = achievement.fraction
                            if (!achievement.earned && fraction != null &&
                                fraction > 0f
                            ) {
                                Spacer(Modifier.height(KnowlySpacing.Xxs))
                                KnowlyProgressIndicator(
                                    progress = { fraction },
                                    contentDescription = stringResource(
                                        R.string.cr_achievement_progress,
                                        achievementName(achievement.def.id),
                                        (fraction * 100).toInt(),
                                    ),
                                )
                            }
                        }
                        KnowlyChip(
                            text = stringResource(
                                if (achievement.earned) {
                                    R.string.cr_achievement_earned
                                } else {
                                    R.string.cr_achievement_locked
                                },
                            ),
                            selected = achievement.earned,
                            icon = if (achievement.earned) {
                                KnowlyIcons.Trophy
                            } else {
                                KnowlyIcons.Circle
                            },
                        )
                    }
                }
            }
        }
        item(key = "gradebook") {
            GradebookSection(
                sessions = sessionGrades,
                decks = library.decks.map { deck ->
                    DeckGradeInput(
                        deckId = deck.id.value,
                        title = deck.title,
                        subject = deck.subject,
                        questionCount = deck.cardCount,
                    )
                },
                courses = courseGrades,
                conceptStats = library.progress.conceptStats,
            )
        }
        item(key = "report") {
            ReportSection(
                sessions = sessionGrades.orEmpty(),
                deckTitles = library.decks.associate {
                    it.id.value to it.title
                },
                nowMs = nowMs,
            )
        }
        item(key = "journal") {
            JournalSection(
                entries = productivity.journal,
                nowMs = nowMs,
                onUpsert = { entry -> scope.launch { store.upsertJournal(entry) } },
                onDelete = { id -> scope.launch { store.deleteJournal(id) } },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalHeatStrip(days: List<Pair<String, Int>>, dailyGoal: Int) {
    val palette = LocalKnowlyPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
        Text(
            text = stringResource(R.string.cr_goal_calendar),
            style = MaterialTheme.typography.titleSmall,
            color = palette.foreground,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        ) {
            days.forEach { (dayKey, answered) ->
                val level = goalHeatLevel(answered, dailyGoal)
                val color = when (level) {
                    0 -> palette.surface2
                    1 -> palette.primary.copy(alpha = 0.25f)
                    2 -> palette.primary.copy(alpha = 0.5f)
                    3 -> palette.primary.copy(alpha = 0.8f)
                    else -> palette.primary
                }
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(color)
                        .semantics {
                            contentDescription = "$dayKey: $answered"
                        },
                )
            }
        }
    }
}

@Composable
private fun ConceptRow(concept: String, correct: Int, total: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = concept,
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.foreground,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(
                R.string.cr_concept_score,
                correct,
                total,
                if (total == 0) 0 else (correct * 100 / total),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

@Composable
private fun JournalSection(
    entries: List<JournalEntryDraft>,
    nowMs: () -> Long,
    onUpsert: (JournalEntryDraft) -> Unit,
    onDelete: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<JournalEntryDraft?>(null) }
    var deleting by remember { mutableStateOf<JournalEntryDraft?>(null) }
    SectionCard(title = stringResource(R.string.cr_journal)) {
        Text(
            text = stringResource(R.string.cr_journal_supporting),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        if (editing == null) {
            AddButton(
                text = stringResource(R.string.cr_journal_new),
                onClick = {
                    val now = nowMs()
                    editing = JournalEntryDraft(
                        id = newLocalId("journal"),
                        createdAtMs = now,
                        updatedAtMs = now,
                    )
                },
            )
        }
        editing?.let { entry ->
            JournalEditor(
                entry = entry,
                onChange = { editing = it },
                onSave = {
                    onUpsert(entry.copy(updatedAtMs = nowMs()))
                    editing = null
                },
                onCancel = { editing = null },
            )
        }
        if (entries.isEmpty() && editing == null) {
            KnowlyEmptyState(
                title = stringResource(R.string.cr_journal_empty_title),
                body = stringResource(R.string.cr_journal_empty_body),
                icon = KnowlyIcons.BookOpen,
            )
        }
        entries.forEach { entry ->
            KnowlyCard(variant = KnowlyCardVariant.Flat) {
                Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement
                            .spacedBy(KnowlySpacing.Md),
                    ) {
                        Text(
                            text = entry.title.ifBlank {
                                stringResource(R.string.cr_untitled)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = LocalKnowlyPalette.current.foreground,
                            modifier = Modifier.weight(1f),
                        )
                        KnowlyChip(text = moodLabel(entry.mood))
                    }
                    Text(
                        text = DateFormat.getDateInstance(DateFormat.MEDIUM)
                            .format(Date(entry.createdAtMs)),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                    if (entry.body.isNotBlank()) {
                        Text(
                            text = entry.body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalKnowlyPalette.current.foreground,
                        )
                    }
                    if (entry.tags.isNotEmpty()) {
                        Text(
                            text = entry.tags.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKnowlyPalette.current.mutedForeground,
                        )
                    }
                    ButtonRow {
                        KnowlyButton(
                            text = stringResource(R.string.cr_edit),
                            onClick = { editing = entry },
                            variant = KnowlyButtonVariant.Secondary,
                            size = KnowlyControlSize.Small,
                        )
                        KnowlyButton(
                            text = stringResource(R.string.cr_delete),
                            onClick = { deleting = entry },
                            variant = KnowlyButtonVariant.Ghost,
                            size = KnowlyControlSize.Small,
                        )
                    }
                }
            }
        }
    }
    deleting?.let { entry ->
        KnowlyConfirmDialog(
            title = stringResource(R.string.cr_journal_delete_title),
            body = stringResource(R.string.cr_journal_delete_body),
            confirmText = stringResource(R.string.cr_delete),
            dismissText = stringResource(R.string.cr_cancel),
            destructive = true,
            closeContentDescription = stringResource(R.string.cr_cancel),
            onConfirm = {
                onDelete(entry.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun JournalEditor(
    entry: JournalEntryDraft,
    onChange: (JournalEntryDraft) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        Field(
            value = entry.title,
            onValueChange = { onChange(entry.copy(title = it)) },
            label = stringResource(R.string.cr_journal_entry_title),
        )
        ChipRow(
            options = JournalMood.entries.map {
                it.wireName to moodLabel(it.wireName)
            },
            selected = entry.mood,
            onSelect = { onChange(entry.copy(mood = it)) },
            label = stringResource(R.string.cr_journal_mood),
        )
        Field(
            value = entry.body,
            onValueChange = { onChange(entry.copy(body = it)) },
            label = stringResource(R.string.cr_journal_body),
            supportingText = stringResource(R.string.cr_journal_body_supporting),
            singleLine = false,
            minLines = 4,
        )
        TagsField(
            values = entry.tags,
            onValuesChange = { onChange(entry.copy(tags = it)) },
            label = stringResource(R.string.cr_tags),
        )
        ButtonRow {
            KnowlyPrimaryButton(
                text = stringResource(R.string.cr_save),
                onClick = onSave,
                enabled = entry.title.isNotBlank() || entry.body.isNotBlank(),
                fillWidth = false,
            )
            KnowlyButton(
                text = stringResource(R.string.cr_cancel),
                onClick = onCancel,
                variant = KnowlyButtonVariant.Secondary,
                size = KnowlyControlSize.Small,
            )
        }
        if (entry.title.isBlank() && entry.body.isBlank()) {
            StatusMessage(
                title = stringResource(R.string.cr_journal_needs_text),
                status = KnowlyStatus.Warning,
            )
        }
    }
}

@Composable
private fun moodLabel(wire: String): String = stringResource(
    when (JournalMood.fromWireName(wire)) {
        JournalMood.GREAT -> R.string.cr_mood_great
        JournalMood.GOOD -> R.string.cr_mood_good
        JournalMood.OKAY -> R.string.cr_mood_okay
        JournalMood.ROUGH -> R.string.cr_mood_rough
    },
)

@Composable
private fun achievementName(id: String): String = stringResource(
    when (id) {
        "first-deck" -> R.string.cr_ach_first_deck
        "hundred" -> R.string.cr_ach_hundred
        "thousand" -> R.string.cr_ach_thousand
        "perfect" -> R.string.cr_ach_perfect
        "streak-7" -> R.string.cr_ach_streak_7
        "streak-30" -> R.string.cr_ach_streak_30
        "night-owl" -> R.string.cr_ach_night_owl
        "early-bird" -> R.string.cr_ach_early_bird
        "deck-master" -> R.string.cr_ach_deck_master
        "quiz-master" -> R.string.cr_ach_quiz_master
        "recall-expert" -> R.string.cr_ach_recall_expert
        "combo-10" -> R.string.cr_ach_combo_10
        else -> R.string.cr_ach_unknown
    },
)

@Composable
private fun achievementDescription(id: String): String = stringResource(
    when (id) {
        "first-deck" -> R.string.cr_ach_first_deck_desc
        "hundred" -> R.string.cr_ach_hundred_desc
        "thousand" -> R.string.cr_ach_thousand_desc
        "perfect" -> R.string.cr_ach_perfect_desc
        "streak-7" -> R.string.cr_ach_streak_7_desc
        "streak-30" -> R.string.cr_ach_streak_30_desc
        "night-owl" -> R.string.cr_ach_night_owl_desc
        "early-bird" -> R.string.cr_ach_early_bird_desc
        "deck-master" -> R.string.cr_ach_deck_master_desc
        "quiz-master" -> R.string.cr_ach_quiz_master_desc
        "recall-expert" -> R.string.cr_ach_recall_expert_desc
        "combo-10" -> R.string.cr_ach_combo_10_desc
        else -> R.string.cr_ach_unknown_desc
    },
)

private fun formatPercent(value: Double?): String =
    value?.let {
        if (it == it.toLong().toDouble()) it.toLong().toString()
        else String.format(java.util.Locale.US, "%.1f", it)
    } ?: "—"

@Composable
private fun dragLineText(line: DragLine): String = when (line) {
    DragLine.NoAttempts -> stringResource(R.string.cr_drag_no_attempts)
    is DragLine.LowestSubject -> stringResource(
        R.string.cr_drag_lowest_subject,
        line.subject,
        formatPercent(line.average),
        line.attempts,
    )
    is DragLine.BelowPass -> stringResource(
        R.string.cr_drag_below_pass,
        line.deckTitle,
        line.passingScore,
        formatPercent(line.average),
        formatPercent(line.best),
    )
    is DragLine.Slipping -> stringResource(
        R.string.cr_drag_slipping,
        line.deckTitle,
        formatPercent(line.points),
    )
    is DragLine.WeakestConcept -> stringResource(
        R.string.cr_drag_weakest,
        line.concept,
        formatPercent(line.accuracy),
        line.correct,
        line.total,
    )
    is DragLine.Unattempted -> if (line.deckTitle != null) {
        stringResource(R.string.cr_drag_unattempted_one, line.deckTitle)
    } else {
        stringResource(R.string.cr_drag_unattempted_many, line.count)
    }
    is DragLine.NothingDragging -> stringResource(
        R.string.cr_drag_nothing,
        formatPercent(line.average),
    )
}

@Composable
private fun GradebookSection(
    sessions: List<SessionGrade>?,
    decks: List<DeckGradeInput>,
    courses: List<CourseGradeInput>,
    conceptStats: Map<String, io.github.frxdwashere.knowly.core.model.ConceptStat>,
) {
    val palette = LocalKnowlyPalette.current
    SectionCard(title = stringResource(R.string.cr_gradebook)) {
        if (sessions == null) {
            Text(
                text = stringResource(R.string.cr_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
            return@SectionCard
        }
        val data = remember(sessions, decks, courses, conceptStats) {
            buildGradebook(decks, courses, sessions, conceptStats)
        }
        if (data.attempts == 0) {
            Text(
                text = stringResource(R.string.cr_gradebook_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
            return@SectionCard
        }
        Text(
            text = stringResource(
                R.string.cr_gradebook_overall,
                formatPercent(data.average),
                formatPercent(data.best),
                data.attempts,
            ),
            style = MaterialTheme.typography.titleSmall,
            color = palette.foreground,
        )
        data.dragSummary.forEach { line ->
            Text(
                text = dragLineText(line),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
        }
        val attemptedSubjects = data.subjects.filter { it.attempts > 0 }
        if (attemptedSubjects.isNotEmpty()) {
            Text(
                text = stringResource(R.string.cr_gradebook_by_subject),
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
            attemptedSubjects.forEach { row ->
                GradeRow(
                    title = row.subject,
                    detail = stringResource(
                        R.string.cr_gradebook_row,
                        formatPercent(row.average),
                        formatPercent(row.best),
                        row.attempts,
                    ),
                )
            }
        }
        if (data.decks.isNotEmpty()) {
            Text(
                text = stringResource(R.string.cr_gradebook_by_deck),
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
            data.decks.forEach { row ->
                GradeRow(
                    title = row.title,
                    detail = when {
                        row.attempts == 0 -> stringResource(
                            R.string.cr_gradebook_unattempted,
                        )
                        row.trend != null -> stringResource(
                            R.string.cr_gradebook_row_trend,
                            formatPercent(row.average),
                            formatPercent(row.best),
                            row.attempts,
                            (if (row.trend > 0) "+" else "") +
                                formatPercent(row.trend),
                        )
                        else -> stringResource(
                            R.string.cr_gradebook_row,
                            formatPercent(row.average),
                            formatPercent(row.best),
                            row.attempts,
                        )
                    },
                )
            }
        }
        val attemptedCourses = data.courses.filter { it.attempts > 0 }
        if (attemptedCourses.isNotEmpty()) {
            Text(
                text = stringResource(R.string.cr_gradebook_by_course),
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
            attemptedCourses.forEach { row ->
                GradeRow(
                    title = row.title,
                    detail = stringResource(
                        R.string.cr_gradebook_course_row,
                        formatPercent(row.average),
                        formatPercent(row.best),
                        row.attempts,
                        row.lessonsCompleted,
                        row.lessonsTotal,
                    ),
                )
            }
        }
        if (data.weakestConcepts.isNotEmpty()) {
            Text(
                text = stringResource(R.string.cr_gradebook_weakest),
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
            data.weakestConcepts.forEach { concept ->
                ConceptRow(concept.concept, concept.correct, concept.total)
            }
        }
    }
}

@Composable
private fun GradeRow(title: String, detail: String) {
    val palette = LocalKnowlyPalette.current
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.foreground,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
        )
    }
}

private fun localDayStartMs(ts: Long): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = ts
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportSection(
    sessions: List<SessionGrade>,
    deckTitles: Map<String, String>,
    nowMs: () -> Long,
) {
    val palette = LocalKnowlyPalette.current
    val context = LocalContext.current
    // Range presets mirror web /report (7/30-day buttons + custom
    // range); Android adds 90/all-time chips instead of date fields.
    var rangeDays by remember { mutableStateOf<Int?>(30) }
    SectionCard(title = stringResource(R.string.cr_report)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            listOf(
                7 to R.string.cr_report_7,
                30 to R.string.cr_report_30,
                90 to R.string.cr_report_90,
            ).forEach { (days, labelRes) ->
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = rangeDays == days,
                    onClick = { rangeDays = days },
                )
            }
            KnowlyChip(
                text = stringResource(R.string.cr_report_all),
                selected = rangeDays == null,
                onClick = { rangeDays = null },
            )
        }
        val now = nowMs()
        val toMs = localDayStartMs(now) + 86_400_000L - 1
        val fromMs = rangeDays?.let {
            localDayStartMs(now) - (it - 1) * 86_400_000L
        } ?: (sessions.minOfOrNull { it.endedAtMs } ?: toMs)
        val report = remember(sessions, fromMs, toMs, deckTitles) {
            buildProgressReport(
                sessions = sessions,
                fromMs = fromMs,
                toMs = toMs,
                deckTitles = deckTitles,
                dayStartMs = ::localDayStartMs,
            )
        }
        if (report.sessions == 0) {
            Text(
                text = stringResource(R.string.cr_report_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
            return@SectionCard
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
        ) {
            KnowlyKpi(
                value = report.sessions.toString(),
                label = stringResource(R.string.cr_report_sessions),
            )
            KnowlyKpi(
                value = report.answered.toString(),
                label = stringResource(R.string.cr_report_answered),
            )
            KnowlyKpi(
                value = "${report.correct} (${report.accuracyPercent}%)",
                label = stringResource(R.string.cr_report_correct),
            )
            KnowlyKpi(
                value = report.xpEarned.toString(),
                label = stringResource(R.string.cr_report_xp),
                icon = KnowlyIcons.Zap,
            )
            KnowlyKpi(
                value = report.minutes.toString(),
                label = stringResource(R.string.cr_report_minutes),
                icon = KnowlyIcons.Clock,
            )
            KnowlyKpi(
                value = stringResource(
                    R.string.cr_report_study_days_value,
                    report.studyDays,
                    report.rangeDays,
                ),
                label = stringResource(R.string.cr_report_study_days),
            )
        }
        val deckRows = report.perDeck.filter { it.title.isNotBlank() }
        if (deckRows.isNotEmpty()) {
            Text(
                text = stringResource(R.string.cr_report_by_deck),
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
            deckRows.forEach { row ->
                GradeRow(
                    title = row.title,
                    detail = stringResource(
                        R.string.cr_report_deck_row,
                        row.sessions,
                        row.answered,
                        row.accuracyPercent,
                    ),
                )
            }
        }
        val shareTitle = stringResource(R.string.cr_report_share_title)
        val rangeLabel = rangeDays?.let {
            stringResource(
                when (it) {
                    7 -> R.string.cr_report_7
                    90 -> R.string.cr_report_90
                    else -> R.string.cr_report_30
                },
            )
        } ?: stringResource(R.string.cr_report_all)
        val shareBody = stringResource(
            R.string.cr_report_share_body,
            rangeLabel,
            report.sessions,
            report.answered,
            report.correct,
            report.accuracyPercent,
            report.xpEarned,
            report.minutes,
            report.studyDays,
            report.rangeDays,
        )
        KnowlyButton(
            text = stringResource(R.string.cr_report_share),
            onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, shareTitle)
                    putExtra(Intent.EXTRA_TEXT, shareBody)
                }
                context.startActivity(
                    Intent.createChooser(send, shareTitle),
                )
            },
        )
    }
}
