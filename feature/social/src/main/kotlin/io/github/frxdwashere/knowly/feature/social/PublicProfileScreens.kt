package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Other-user profile panel (Track Z): web ProfileCard parity —
 * avatar emoji, display name + verified, @username, school/grade,
 * About Me, recent activity (only when genuinely known), member
 * since, XP/streak showcase — then the owner's published decks
 * with remix. Unknown stats render as unknown, never zeroes;
 * a private profile renders the honest not-available state.
 * Bound Edition components only, status never colour-only.
 */
@Composable
fun PublicProfilePanel(
    state: PublicProfileUiState,
    onClose: () -> Unit,
    onRetry: (() -> Unit)? = null,
    onRemixDeck: ((PublishedDeck) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("public_profile_panel"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlySectionHeader(
                text = stringResource(R.string.social_profile_view),
            )
            KnowlyButton(
                text = stringResource(R.string.social_profile_close),
                onClick = onClose,
                variant = KnowlyButtonVariant.Ghost,
                modifier = Modifier.testTag("public_profile_close"),
            )
        }

        when (state.error) {
            PublicProfileError.NOT_AVAILABLE -> {
                KnowlyBanner(
                    title = stringResource(
                        R.string.social_profile_not_available_title,
                    ),
                    body = stringResource(
                        R.string.social_profile_not_available_body,
                    ),
                    status = KnowlyStatus.Info,
                    icon = KnowlyIcons.ShieldCheck,
                    modifier = Modifier.testTag(
                        "public_profile_not_available",
                    ),
                )
                return@Column
            }
            PublicProfileError.FAILED -> {
                KnowlyBanner(
                    title = stringResource(
                        R.string.social_profile_load_failed_title,
                    ),
                    body = stringResource(
                        R.string.social_profile_load_failed_body,
                    ),
                    status = KnowlyStatus.Warning,
                    icon = KnowlyIcons.WifiOff,
                    modifier = Modifier.testTag(
                        "public_profile_load_failed",
                    ),
                )
                if (onRetry != null) {
                    KnowlyButton(
                        text = stringResource(R.string.social_retry),
                        onClick = onRetry,
                        modifier = Modifier.testTag(
                            "public_profile_retry",
                        ),
                    )
                }
                // Known card data below is still shown: it came
                // from the friends/league/activity row the user
                // tapped, not from the failed fetch.
            }
            null -> Unit
        }

        if (state.loading) {
            Text(
                text = stringResource(R.string.social_profile_loading),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("public_profile_loading"),
            )
        }

        ProfileCardContent(
            profile = state.profile,
            recentActivity = state.recentActivity,
        )

        Text(
            text = stringResource(R.string.social_profile_privacy_note),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )

        PublishedDecksSection(state, onRemixDeck)
    }
}

/** The card itself; also used for the own-profile summary. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ProfileCardContent(
    profile: SocialProfile,
    recentActivity: ActivityItem? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("profile_card_${profile.accountId.value}"),
        variant = KnowlyCardVariant.Flat,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(
                KnowlySpacing.Sm,
            ),
        ) {
            Text(
                text = profile.avatarEmoji ?: "🌊",
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.testTag("profile_avatar"),
            )
            Column(modifier = Modifier.weight(1f)) {
                if (profile.displayName.isNotBlank()) {
                    Text(
                        text = profile.displayName,
                        style = KnowlyTextStyles.CardTitle,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                val meta = listOfNotNull(
                    profile.username.takeIf { it.isNotBlank() }
                        ?.let { "@$it" }
                        ?: stringResource(
                            R.string.social_profile_no_username,
                        ),
                    profile.school,
                    profile.gradeLevel,
                ).joinToString(" · ")
                Text(
                    text = meta,
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
            }
            if (profile.isVerified) {
                KnowlyChip(
                    text = stringResource(
                        R.string.social_profile_verified,
                    ),
                    selected = true,
                )
            }
        }

        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlySectionHeader(
            text = stringResource(R.string.social_profile_about),
        )
        Text(
            text = profile.bio
                ?: stringResource(R.string.social_profile_no_bio),
            style = KnowlyTextStyles.Description,
            color = if (profile.bio == null) {
                palette.mutedForeground
            } else {
                palette.foreground
            },
        )

        if (recentActivity != null) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlySectionHeader(
                text = stringResource(
                    R.string.social_profile_recent_activity,
                ),
            )
            Text(
                text = recentActivity.summary,
                style = KnowlyTextStyles.Description,
                modifier = Modifier.testTag("profile_recent_activity"),
            )
        }

        profile.memberSinceEpochMs?.let { since ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            val dateFormat = remember {
                DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                    .withLocale(Locale.getDefault())
                    .withZone(ZoneId.systemDefault())
            }
            Text(
                text = stringResource(
                    R.string.social_profile_member_since,
                    dateFormat.format(Instant.ofEpochMilli(since)),
                ),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("profile_member_since"),
            )
        }

        Spacer(Modifier.height(KnowlySpacing.Sm))
        KnowlySectionHeader(
            text = stringResource(R.string.social_profile_showcase),
        )
        if (profile.totalXp == null &&
            profile.currentStreak == null &&
            profile.longestStreak == null
        ) {
            Text(
                text = stringResource(
                    R.string.social_profile_stats_unknown,
                ),
                style = KnowlyTextStyles.Description,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("profile_stats_unknown"),
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(
                    KnowlySpacing.Md,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    KnowlySpacing.Xs,
                ),
            ) {
                profile.totalXp?.let { xp ->
                    ShowcaseStat(
                        value = xp.toString(),
                        label = stringResource(
                            R.string.social_profile_total_xp,
                        ),
                        testTag = "profile_total_xp",
                    )
                }
                profile.currentStreak?.let { streak ->
                    ShowcaseStat(
                        value = pluralStringResource(
                            R.plurals.social_profile_streak_days,
                            streak,
                            streak,
                        ),
                        label = stringResource(
                            R.string.social_profile_current_streak,
                        ),
                        testTag = "profile_current_streak",
                    )
                }
                profile.longestStreak?.let { streak ->
                    ShowcaseStat(
                        value = pluralStringResource(
                            R.plurals.social_profile_streak_days,
                            streak,
                            streak,
                        ),
                        label = stringResource(
                            R.string.social_profile_longest_streak,
                        ),
                        testTag = "profile_longest_streak",
                    )
                }
            }
        }
    }
}

@Composable
private fun ShowcaseStat(value: String, label: String, testTag: String) {
    Column(modifier = Modifier.testTag(testTag)) {
        Text(text = value, style = KnowlyTextStyles.CardTitle)
        Text(
            text = label,
            style = KnowlyTextStyles.Meta,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PublishedDecksSection(
    state: PublicProfileUiState,
    onRemixDeck: ((PublishedDeck) -> Unit)?,
) {
    val palette = LocalKnowlyPalette.current
    KnowlySectionHeader(
        text = stringResource(R.string.social_profile_decks_title),
    )
    when {
        state.decksError -> Text(
            text = stringResource(
                R.string.social_profile_decks_failed,
            ),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("profile_decks_failed"),
        )
        state.decks == null -> Text(
            text = stringResource(
                if (state.loading) {
                    R.string.social_profile_loading
                } else {
                    R.string.social_profile_decks_unavailable
                },
            ),
            style = KnowlyTextStyles.Description,
            color = palette.mutedForeground,
            modifier = Modifier.testTag("profile_decks_unavailable"),
        )
        state.decks.isEmpty() -> KnowlyEmptyState(
            title = stringResource(
                R.string.social_profile_decks_title,
            ),
            body = stringResource(
                R.string.social_profile_decks_empty,
            ),
            icon = KnowlyIcons.BookOpen,
            modifier = Modifier.testTag("profile_decks_empty"),
        )
        else -> Column(
            verticalArrangement = Arrangement.spacedBy(
                KnowlySpacing.Sm,
            ),
        ) {
            for (deck in state.decks) {
                KnowlyCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("published_deck_${deck.id}"),
                    variant = KnowlyCardVariant.Flat,
                ) {
                    Text(
                        text = deck.title,
                        style = KnowlyTextStyles.CardTitle,
                        modifier = Modifier.semantics { heading() },
                    )
                    val meta = listOf(
                        deck.subject ?: stringResource(
                            R.string.social_profile_deck_general,
                        ),
                        pluralStringResource(
                            R.plurals.social_share_questions,
                            deck.questionCount,
                            deck.questionCount,
                        ),
                        pluralStringResource(
                            R.plurals.social_profile_deck_remixes,
                            deck.remixCount,
                            deck.remixCount,
                        ),
                    ).joinToString(" · ")
                    Text(
                        text = meta,
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                    )
                    deck.description?.let { description ->
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = description,
                            style = KnowlyTextStyles.Description,
                        )
                    }
                    if (deck.tags.isNotEmpty()) {
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        FlowRow(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                        ) {
                            for (tag in deck.tags) {
                                KnowlyChip(text = tag)
                            }
                        }
                    }
                    if (onRemixDeck != null) {
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        val remixed = deck.id in state.remixedDeckIds
                        KnowlyButton(
                            text = stringResource(
                                when {
                                    state.remixingDeckId == deck.id ->
                                        R.string.social_remix_busy
                                    remixed ->
                                        R.string.social_remix_done
                                    else -> R.string.social_remix_button
                                },
                            ),
                            onClick = { onRemixDeck(deck) },
                            enabled = state.remixingDeckId == null &&
                                !remixed,
                            modifier = Modifier.testTag(
                                "remix_deck_${deck.id}",
                            ),
                        )
                        if (state.remixErrorDeckId == deck.id) {
                            Text(
                                text = stringResource(
                                    R.string.social_remix_failed,
                                ),
                                style = KnowlyTextStyles.Description,
                                color = palette.mutedForeground,
                                modifier = Modifier.testTag(
                                    "remix_error_${deck.id}",
                                ),
                            )
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.social_remix_note),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
    }
}
