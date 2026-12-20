package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLogo
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.knowlyDotGrid
import io.github.frxdwashere.knowly.core.domain.levelFromXp
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.feature.home.library.continueDecks
import io.github.frxdwashere.knowly.feature.home.library.reviewSummary

/**
 * Bound Edition page scaffold: paper background (dot-grid only on
 * threshold surfaces such as Home, off in Potato via the design
 * system), window-class gutter, a centred reading column on wide
 * windows, and the web PageHeader anatomy — coral rule, mono eyebrow,
 * display title, calm description.
 *
 * The header takes focus on entry so TalkBack/keyboard users start at
 * the top of the new screen instead of wherever focus was (H12). At
 * 200% text the header simply grows; nothing is fixed-height.
 */
@Composable
internal fun ScreenScaffold(
    title: String,
    eyebrow: String? = null,
    description: String? = null,
    compactTitle: Boolean = false,
    dotGrid: Boolean = false,
    backLabel: String? = null,
    onBack: (() -> Unit)? = null,
    topContent: (@Composable () -> Unit)? = null,
    headerActions: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(title) {
        runCatching { titleFocus.requestFocus() }
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .then(if (dotGrid) Modifier.knowlyDotGrid() else Modifier),
    ) {
        val gutter = KnowlySpacing.gutterForWidth(maxWidth)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = gutter, vertical = KnowlySpacing.Lg),
        ) {
            if (topContent != null) {
                topContent()
                Spacer(Modifier.height(KnowlySpacing.Md))
            }
            if (backLabel != null && onBack != null) {
                KnowlyButton(
                    text = backLabel,
                    onClick = onBack,
                    variant = KnowlyButtonVariant.Ghost,
                    leadingIcon = KnowlyIcons.ChevronLeft,
                )
                Spacer(Modifier.height(KnowlySpacing.Xs))
            }
            // Auto-focus above is for TalkBack/keyboard start-at-top;
            // the ring is keyboard-only, never shown for the initial
            // programmatic/touch focus (Fred spotted it as a red box
            // around the Home title in the Wave 2 screenshot).
            var headerFocused by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .focusRequester(titleFocus)
                    .onFocusChanged { headerFocused = it.isFocused }
                    .focusable()
                    .then(
                        if (headerFocused && LocalInputModeManager.current.inputMode == InputMode.Keyboard) {
                            Modifier.border(
                                KnowlyBorder.Focus,
                                palette.primary,
                                RoundedCornerShape(KnowlyRadius.Card),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .padding(KnowlySpacing.Xxs),
            ) {
                KnowlyPageHeader(
                    title = title,
                    eyebrow = eyebrow,
                    description = description,
                    compactTitle = compactTitle,
                    actions = headerActions,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Xl))
            // Bound the content height: a LazyColumn inside a
            // wrap-height Column never scrolls (found by the API 26
            // smoke: Start Daily Review below the fold, unreachable).
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content()
            }
        }
    }
}

/**
 * Home, fed by the repository [LibraryState]: brand row with streak/XP
 * chips, greeting header, profile banner (demo always labelled, with
 * exit/re-enter), due + new KPI, continue-studying decks, progress,
 * and an import call to action when the library is empty.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    state: LibraryState,
    onStartReview: () -> Unit,
    onOpenDeck: (String) -> Unit,
    onImportExport: () -> Unit,
    onExitDemo: () -> Unit,
    onReenterDemo: () -> Unit,
    onOpenFeature: (String) -> Unit = {},
) {
    val summary = reviewSummary(state)
    val palette = LocalKnowlyPalette.current
    ScreenScaffold(
        title = stringResource(
            if (state.isDemo) {
                R.string.w3l_home_greeting_demo
            } else {
                R.string.w3l_home_greeting
            },
        ),
        eyebrow = stringResource(R.string.w5_home_eyebrow),
        dotGrid = true,
        topContent = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KnowlyLogo(contentDescription = stringResource(R.string.home_title))
                    Spacer(Modifier.width(KnowlySpacing.Sm))
                    Text(
                        text = stringResource(R.string.home_title),
                        style = KnowlyTextStyles.CardTitle,
                        color = palette.foreground,
                    )
                }
                if (state.progress.streak > 0) {
                    KnowlyChip(
                        text = stringResource(
                            R.string.w3l_streak_days,
                            state.progress.streak,
                        ),
                        icon = KnowlyIcons.Flame,
                    )
                }
                KnowlyChip(
                    text = stringResource(R.string.w3s_xp, state.progress.xp.toInt()),
                    icon = KnowlyIcons.Zap,
                )
            }
        },
    ) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
            if (state.isEmpty) {
                item {
                    if (state.isDemo) {
                        // Demo isolation (H9): never invite importing into
                        // the demo; the banner above offers the exit.
                        EmptyStateCard(
                            title = stringResource(R.string.w4_home_empty_demo_title),
                            body = stringResource(R.string.w4_home_empty_demo_body),
                            icon = KnowlyIcons.FlaskConical,
                        )
                    } else {
                        EmptyStateCard(
                            title = stringResource(R.string.home_empty_title),
                            body = stringResource(R.string.home_empty_body),
                            actionText = stringResource(R.string.w3l_import_cta),
                            onAction = onImportExport,
                            icon = KnowlyIcons.Library,
                        )
                    }
                }
            } else {
                item {
                    KnowlyCard {
                        KnowlySectionHeader(
                            stringResource(R.string.home_due_title),
                            eyebrow = stringResource(R.string.w5_review_eyebrow),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KnowlyKpi(
                                value = summary.due.toString(),
                                label = stringResource(R.string.w5_due_label),
                                valueColor = palette.primary,
                                icon = KnowlyIcons.RotateCcw,
                            )
                            KnowlyKpi(
                                value = summary.newIncluded.toString(),
                                label = stringResource(R.string.w5_new_label),
                                icon = KnowlyIcons.Sparkles,
                            )
                            KnowlyKpi(
                                value = summary.total.toString(),
                                label = stringResource(R.string.w5_total_label),
                                icon = KnowlyIcons.ListChecks,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        BodyText(
                            when {
                                summary.due > 0 && summary.newAvailable > 0 ->
                                    stringResource(
                                        R.string.w3l_due_new_body,
                                        summary.due,
                                        summary.newAvailable,
                                    )
                                summary.due > 0 ->
                                    stringResource(R.string.w3l_due_only_body, summary.due)
                                summary.newAvailable > 0 ->
                                    stringResource(
                                        R.string.w3l_new_only_body,
                                        summary.newAvailable,
                                    )
                                else -> stringResource(R.string.w3l_nothing_due_body)
                            },
                        )
                        if (summary.hasWork) {
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.home_start_review),
                                onClick = onStartReview,
                                leadingIcon = KnowlyIcons.Play,
                            )
                        }
                    }
                }
                item {
                    KnowlySectionHeader(
                        stringResource(R.string.home_continue),
                        modifier = Modifier.padding(top = KnowlySpacing.Md),
                    )
                }
                items(continueDecks(state.decks), key = { it.id.value }) { deck ->
                    DeckSummaryRow(deck = deck, onClick = { onOpenDeck(deck.id.value) })
                }
            }
            item {
                KnowlyCard {
                    KnowlySectionHeader(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_title
                            } else {
                                R.string.w3l_profile_local_title
                            },
                        ),
                        eyebrow = stringResource(
                            if (state.isDemo) {
                                R.string.w4_profile_demo
                            } else {
                                R.string.w4_profile_local
                            },
                        ),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(
                        stringResource(
                            if (state.isDemo) {
                                R.string.demo_banner_body
                            } else {
                                R.string.w3l_profile_local_body
                            },
                        ),
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    if (state.isDemo) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_profile_demo_exit),
                            onClick = onExitDemo,
                            fillWidth = false,
                        )
                    } else {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3l_profile_demo_reenter),
                            onClick = onReenterDemo,
                            fillWidth = false,
                        )
                    }
                }
            }
            item {
                FeatureEntriesCard(
                    routes = listOf(
                        FeatureRoute.READER, FeatureRoute.CREATE, FeatureRoute.STUDY,
                    ),
                    onOpenFeature = onOpenFeature,
                )
            }
            item {
                val level = levelFromXp(state.progress.xp)
                val levelProgressText = stringResource(
                    R.string.w3l_level_progress,
                    level.intoLevel,
                    level.needed,
                )
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3l_progress_title))
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        KnowlyKpi(
                            value = level.level.toString(),
                            label = stringResource(R.string.w5_level_label),
                            icon = KnowlyIcons.Trophy,
                        )
                        KnowlyKpi(
                            value = state.progress.xp.toString(),
                            label = stringResource(R.string.w5_xp_label),
                            icon = KnowlyIcons.Zap,
                        )
                        KnowlyKpi(
                            value = state.progress.streak.toString(),
                            label = stringResource(R.string.w5_streak_label),
                            icon = KnowlyIcons.Flame,
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlyProgressIndicator(
                        progress = { (level.pct / 100.0).toFloat().coerceIn(0f, 1f) },
                        contentDescription = levelProgressText,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    BodyText(levelProgressText)
                    if (state.progress.streak == 0) {
                        Spacer(Modifier.height(KnowlySpacing.Xxs))
                        BodyText(stringResource(R.string.w3l_streak_none))
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Xl))
            }
        }
    }
}
