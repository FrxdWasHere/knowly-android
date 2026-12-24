package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.ReadinessItem
import io.github.frxdwashere.knowly.core.domain.examReadiness
import io.github.frxdwashere.knowly.data.library.LibraryState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.frxdwashere.knowly.feature.home.library.decksWithWork
import io.github.frxdwashere.knowly.feature.home.library.reviewSummary

/**
 * Review, spacious redesign: one hero card whose only loud element
 * is Start Daily Review (due/new/total as a calm strip, plain-words
 * cap explanation under the button), then a light per-deck list for
 * decks with work waiting, the exam planner, and Explore last.
 * Caught-up is a dashed empty state, not a content card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(
    state: LibraryState,
    onStartReview: () -> Unit,
    onStartDeck: (String) -> Unit,
    onOpenFeature: (String) -> Unit = {},
    readinessItems: List<ReadinessItem> = emptyList(),
    examPlanDate: String = "",
    examPlanCapacity: Int = 30,
    onSaveExamPlan: (String, Int) -> Unit = { _, _ -> },
) {
    // Memoised like Home/Library: decksWithWork filters and sorts
    // (lowercasing titles in its comparator) on every recomposition
    // otherwise.
    val summary = remember(state) { reviewSummary(state) }
    val workDecks = remember(state.decks) { decksWithWork(state.decks) }
    val palette = LocalKnowlyPalette.current
    ScreenScaffold(
        title = stringResource(R.string.review_title),
        eyebrow = stringResource(R.string.w5_review_eyebrow),
        description = stringResource(R.string.review_body),
        compactTitle = true,
    ) {
        // Rows carry their own padding/divider; sections add their
        // own SectionGap top padding, so the list itself adds none.
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(bottom = KnowlySpacing.Xl),
        ) {
            if (state.isDemo) {
                item(contentType = "banner") { DemoBanner() }
            }
            if (!summary.hasWork) {
                item(contentType = "empty") {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    // Web 1278dce: no decks at all is its own state,
                    // not "caught up" — say so and offer Create.
                    val noDecks = !state.isDemo && state.isEmpty
                    EmptyStateCard(
                        title = stringResource(
                            if (noDecks) {
                                R.string.home_empty_title
                            } else {
                                R.string.w3l_review_empty_title
                            },
                        ),
                        body = stringResource(
                            when {
                                state.isDemo -> R.string.w4_review_empty_demo_body
                                noDecks -> R.string.w6_review_no_decks_body
                                else -> R.string.w3l_review_caught_up_body
                            },
                        ),
                        actionText = if (noDecks) {
                            stringResource(R.string.w6_review_open_create)
                        } else {
                            null
                        },
                        onAction = if (noDecks) {
                            { onOpenFeature(FeatureRoute.CREATE) }
                        } else {
                            null
                        },
                        icon = if (noDecks) {
                            KnowlyIcons.Library
                        } else {
                            KnowlyIcons.Trophy
                        },
                    )
                }
            } else {
                item(contentType = "summary") {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlyCard(contentPadding = PaddingValues(CardPaddingRoomy)) {
                        CalmSectionHeader(
                            stringResource(R.string.w3l_review_summary_title),
                            eyebrow = stringResource(R.string.w5_review_eyebrow),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Lg))
                        SummaryStrip(
                            bordered = false,
                            items = listOf(
                                SummaryItem(
                                    value = summary.due.toString(),
                                    label = stringResource(R.string.w5_due_label),
                                    icon = KnowlyIcons.RotateCcw,
                                    accent = palette.primary,
                                    valueColor = palette.primary,
                                ),
                                SummaryItem(
                                    value = summary.newIncluded.toString(),
                                    label = stringResource(R.string.w5_new_label),
                                    icon = KnowlyIcons.Sparkles,
                                    accent = palette.accent,
                                ),
                                SummaryItem(
                                    value = summary.total.toString(),
                                    label = stringResource(R.string.w5_total_label),
                                    icon = KnowlyIcons.ListChecks,
                                    accent = palette.accent,
                                ),
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Lg))
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.home_start_review),
                            onClick = onStartReview,
                            leadingIcon = KnowlyIcons.Play,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        BodyText(
                            pluralStringResource(
                                R.plurals.w3l_review_due_uncapped,
                                summary.due, summary.due,
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        BodyText(
                            if (summary.newCapped) {
                                stringResource(
                                    R.string.w3l_review_new_capped,
                                    summary.newIncluded,
                                    pluralStringResource(
                                        R.plurals.home_count_new_cards,
                                        summary.newAvailable,
                                        summary.newAvailable,
                                    ),
                                    summary.newCap,
                                )
                            } else {
                                pluralStringResource(
                                    R.plurals.w3l_review_new_all,
                                    summary.newIncluded,
                                    summary.newIncluded, summary.newCap,
                                )
                            },
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        BodyText(
                            pluralStringResource(R.plurals.w3l_review_total, summary.total, summary.total),
                        )
                    }
                }
                if (workDecks.isNotEmpty()) {
                    item(contentType = "header") {
                        CalmSectionHeader(
                            stringResource(R.string.review_by_deck),
                            modifier = Modifier.padding(
                                top = SectionGap,
                                bottom = KnowlySpacing.Xs,
                            ),
                        )
                    }
                    items(workDecks, key = { it.id.value }, contentType = { "deck-row" }) { deck ->
                        DeckSummaryRow(
                            deck = deck,
                            onClick = { onStartDeck(deck.id.value) },
                            actionLabelRes = R.string.w4_start_review_deck,
                        )
                    }
                }
            }
            item(contentType = "planner") {
                Spacer(Modifier.height(SectionGap))
                ExamReadinessPlanner(
                    items = readinessItems,
                    examPlanDate = examPlanDate,
                    capacity = examPlanCapacity,
                    onSaveExamPlan = onSaveExamPlan,
                )
            }
            item(contentType = "feature-entries") {
                Spacer(Modifier.height(SectionGap))
                FeatureEntriesCard(
                    routes = FeatureRoute.REVIEW_ENTRIES,
                    onOpenFeature = onOpenFeature,
                )
            }
        }
    }
}

/**
 * Exam-readiness planner (web Feature 128 panel): exam date + daily
 * pace persist device-locally; the plan is the shared-budget
 * [examReadiness] computation over deck + exam-grade cards. Date and
 * pace step with chips/buttons (48dp targets, no text-field parsing),
 * and the verdict is a polite live region.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExamReadinessPlanner(
    items: List<ReadinessItem>,
    examPlanDate: String,
    capacity: Int,
    onSaveExamPlan: (String, Int) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val examDate = remember(examPlanDate) {
        examPlanDate.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
    val plan = remember(items, examDate, capacity) {
        examDate?.let { date ->
            examReadiness(
                items = items,
                examDateMs = date.atStartOfDay(zone).toInstant().toEpochMilli(),
                nowMs = System.currentTimeMillis(),
                dailyCapacity = capacity,
                zoneId = zone,
            )
        }
    }
    val dateFormat = remember {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    }
    fun formatMs(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().format(dateFormat)

    // Hoisted: stringResource is composable, semantics lambdas are not.
    val prevDayLabel = stringResource(R.string.w6_readiness_prev_day)
    val nextDayLabel = stringResource(R.string.w6_readiness_next_day)
    val capacityLessLabel = stringResource(R.string.w6_readiness_capacity_less)
    val capacityMoreLabel = stringResource(R.string.w6_readiness_capacity_more)
    KnowlyCard(
        contentPadding = PaddingValues(CardPaddingCalm),
        modifier = Modifier.testTag("exam-readiness-planner"),
    ) {
        CalmSectionHeader(
            stringResource(R.string.w6_readiness_title),
            eyebrow = stringResource(R.string.w5_review_eyebrow),
        )
        Spacer(Modifier.height(KnowlySpacing.Sm))
        BodyText(stringResource(R.string.w6_readiness_body))
        Spacer(Modifier.height(KnowlySpacing.Md))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            for (offset in listOf(0, 3, 7, 14, 30)) {
                val date = today.plusDays(offset.toLong())
                KnowlyChip(
                    text = if (offset == 0) {
                        stringResource(R.string.w6_readiness_today)
                    } else {
                        stringResource(R.string.w6_readiness_in_days, offset)
                    },
                    selected = examDate == date,
                    onClick = { onSaveExamPlan(date.toString(), capacity) },
                )
            }
        }
        if (examDate != null) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                KnowlyChip(
                    text = "−1",
                    // Spoken label, not "minus one": the glyph alone
                    // never says what it steps (strings existed
                    // EN/FIL but were never wired).
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        contentDescription =
                            prevDayLabel
                    },
                    onClick = {
                        onSaveExamPlan(examDate.minusDays(1).toString(), capacity)
                    },
                )
                KnowlyChip(
                    text = stringResource(
                        R.string.w6_readiness_exam_date,
                        examDate.format(dateFormat),
                    ),
                    selected = true,
                )
                KnowlyChip(
                    text = "+1",
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        contentDescription =
                            nextDayLabel
                    },
                    onClick = {
                        onSaveExamPlan(examDate.plusDays(1).toString(), capacity)
                    },
                )
            }
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            KnowlyChip(
                text = "−5",
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription =
                        capacityLessLabel
                },
                enabled = capacity > 1,
                onClick = {
                    onSaveExamPlan(
                        examPlanDate, (capacity - 5).coerceIn(1, 200),
                    )
                },
            )
            KnowlyChip(
                text = stringResource(R.string.w6_readiness_capacity, capacity),
                selected = true,
            )
            KnowlyChip(
                text = "+5",
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription =
                        capacityMoreLabel
                },
                enabled = capacity < 200,
                onClick = {
                    onSaveExamPlan(
                        examPlanDate, (capacity + 5).coerceIn(1, 200),
                    )
                },
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        when {
            plan == null -> BodyText(stringResource(R.string.w6_readiness_choose))
            plan.workload == 0 -> BodyText(
                stringResource(R.string.w6_readiness_ready),
            )
            else -> {
                Text(
                    text = pluralStringResource(
                        R.plurals.w6_readiness_per_day,
                        plan.cardsPerDay, plan.cardsPerDay,
                    ) + " · " + stringResource(
                        R.string.w6_readiness_workload,
                        pluralStringResource(
                            R.plurals.home_count_cards,
                            plan.workload, plan.workload,
                        ),
                        pluralStringResource(
                            R.plurals.home_count_days_left,
                            plan.daysLeft, plan.daysLeft,
                        ),
                    ),
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
                KnowlyChip(
                    text = stringResource(
                        if (plan.onTrack) {
                            R.string.w6_readiness_on_track
                        } else {
                            R.string.w6_readiness_late
                        },
                        formatMs(plan.readyOnMs),
                    ),
                    icon = if (plan.onTrack) {
                        KnowlyIcons.Check
                    } else {
                        KnowlyIcons.TriangleAlert
                    },
                    selected = plan.onTrack,
                )
                for (deck in plan.perDeck.filter { it.workload > 0 }) {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    BodyText(
                        stringResource(
                            R.string.w6_readiness_deck,
                            deck.deckTitle, deck.cardsPerDay,
                            formatMs(deck.readyOnMs),
                        ),
                    )
                    BodyText(
                        pluralStringResource(
                            R.plurals.w6_readiness_deck_workload,
                            deck.workload, deck.workload,
                        ) + if (deck.draggingConcepts.isEmpty()) {
                            ""
                        } else {
                            " · " + stringResource(
                                R.string.w6_readiness_dragging,
                                deck.draggingConcepts.joinToString(", ") {
                                    "${it.first} (${it.second})"
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}
