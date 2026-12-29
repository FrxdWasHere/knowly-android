package io.github.frxdwashere.knowly.feature.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.identity.AccountId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Streak races screen (Track AG), mirroring web
 * `src/routes/_authenticated/streak-races.tsx` +
 * `src/components/social/streak-races.tsx`: start-a-race form
 * (friend + 7/14/30 length), challenges for you, waiting for
 * acceptance, active races with per-player day dots, finished.
 * Loading judges races through the repository (backfill +
 * evaluate), exactly like the web route. There is no manual
 * "I studied" button — studying counts after any session.
 *
 * One deliberate fix vs web: the active-race status line always
 * reports MY studied-today state; web reports the opponent's
 * when I am player B. Everything else matches.
 *
 * [repository] null (signed out / demo / local) renders the
 * gated state and makes no requests. [friends] is the accepted
 * friends list; [studyDays] is local `Progress.studyDays`.
 */

private sealed interface StreakRacesLoad {
    data object Loading : StreakRacesLoad
    data object Error : StreakRacesLoad
    data class Ready(
        val races: List<StreakRace>,
        val daysByRace: Map<String, List<StreakRaceDay>>,
    ) : StreakRacesLoad
}

@Composable
fun StreakRacesScreen(
    repository: StreakRaceRepository?,
    friends: List<Friend>,
    studyDays: Map<String, Int>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKnowlyPalette.current
    val scope = rememberCoroutineScope()
    var load by remember(repository) {
        mutableStateOf<StreakRacesLoad>(StreakRacesLoad.Loading)
    }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val myId = repository?.myAccountId()

    val sentTemplate = stringResource(R.string.streak_race_create_sent)
    val createFailed = stringResource(R.string.streak_race_create_failed)
    val actionFailed = stringResource(R.string.streak_race_action_failed)
    val acceptedText = stringResource(R.string.streak_race_accepted)
    val cancelledText = stringResource(R.string.streak_race_cancelled)

    suspend fun reload() {
        val repo = repository ?: return
        try {
            val races = repo.races(studyDays)
            val days = races
                .filter {
                    it.status == StreakRaceStatus.ACTIVE ||
                        it.status == StreakRaceStatus.COMPLETED
                }
                .associate { race ->
                    race.id to runCatching { repo.raceDays(race.id) }
                        .getOrDefault(emptyList())
                }
            load = StreakRacesLoad.Ready(races, days)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Honest error state; never render a fake empty list.
            if (load !is StreakRacesLoad.Ready) {
                load = StreakRacesLoad.Error
            } else {
                message = actionFailed
                messageIsError = true
            }
        }
    }

    LaunchedEffect(repository) {
        if (repository != null) reload()
    }

    fun act(
        failureText: String,
        successText: (StreakRace) -> String,
        block: suspend (StreakRaceRepository) -> StreakRace,
    ) {
        val repo = repository ?: return
        if (busy) return
        busy = true
        scope.launch {
            try {
                val result = block(repo)
                message = successText(result)
                messageIsError = false
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = failureText
                messageIsError = true
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth()
            .testTag("streak_races_screen"),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        KnowlySectionHeader(
            text = stringResource(R.string.streak_race_title),
            eyebrow = stringResource(R.string.streak_race_eyebrow),
        )
        Text(
            text = stringResource(R.string.streak_race_description),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )

        if (repository == null || myId == null) {
            KnowlyEmptyState(
                title = stringResource(R.string.streak_race_gated_title),
                body = stringResource(R.string.streak_race_gated_body),
                icon = KnowlyIcons.Flame,
                modifier = Modifier.testTag("streak_race_gated"),
            )
            return@Column
        }

        message?.let { text ->
            Text(
                text = text,
                style = KnowlyTextStyles.Meta,
                color = if (messageIsError) {
                    palette.primary
                } else {
                    palette.mutedForeground
                },
                modifier = Modifier.testTag("streak_race_message"),
            )
        }

        when (val state = load) {
            StreakRacesLoad.Loading -> Text(
                text = stringResource(R.string.streak_race_loading),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
                modifier = Modifier.testTag("streak_race_loading"),
            )

            StreakRacesLoad.Error -> KnowlyEmptyState(
                title = stringResource(R.string.streak_race_error_title),
                body = stringResource(R.string.streak_race_error_body),
                icon = KnowlyIcons.Flame,
                actionText = stringResource(R.string.streak_race_retry),
                onAction = {
                    load = StreakRacesLoad.Loading
                    scope.launch { reload() }
                },
                modifier = Modifier.testTag("streak_race_error"),
            )

            is StreakRacesLoad.Ready -> {
                CreateStreakRaceCard(
                    friends = friends.filter {
                        it.state == FriendshipState.ACCEPTED
                    },
                    busy = busy,
                    onCreate = { friendId, duration ->
                        act(
                            failureText = createFailed,
                            successText = {
                                sentTemplate.format(duration)
                            },
                        ) { repo -> repo.createRace(friendId, duration) }
                    },
                )

                val sections = splitStreakRaceSections(state.races, myId)
                RaceSection(
                    titleRes = R.string.streak_race_section_incoming,
                    races = sections.incoming,
                    daysByRace = state.daysByRace,
                    myId = myId,
                    busy = busy,
                    tag = "incoming",
                    onAccept = { race ->
                        act(actionFailed, { acceptedText }) { repo ->
                            repo.acceptRace(race.id)
                        }
                    },
                    onCancel = { race ->
                        act(actionFailed, { cancelledText }) { repo ->
                            repo.cancelRace(race.id)
                        }
                    },
                )
                RaceSection(
                    titleRes = R.string.streak_race_section_waiting,
                    races = sections.waiting,
                    daysByRace = state.daysByRace,
                    myId = myId,
                    busy = busy,
                    tag = "waiting",
                    onAccept = {},
                    onCancel = { race ->
                        act(actionFailed, { cancelledText }) { repo ->
                            repo.cancelRace(race.id)
                        }
                    },
                )
                KnowlySectionHeader(
                    text = stringResource(
                        R.string.streak_race_section_active,
                    ),
                )
                if (sections.active.isEmpty()) {
                    Text(
                        text = stringResource(
                            R.string.streak_race_active_empty,
                        ),
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                        modifier = Modifier.testTag("streak_race_active_empty"),
                    )
                }
                for (race in sections.active) {
                    StreakRaceCard(
                        race = race,
                        days = state.daysByRace[race.id].orEmpty(),
                        myId = myId,
                        busy = busy,
                        onAccept = {},
                        onCancel = {
                            act(actionFailed, { cancelledText }) { repo ->
                                repo.cancelRace(race.id)
                            }
                        },
                    )
                }
                RaceSection(
                    titleRes = R.string.streak_race_section_finished,
                    races = sections.finished,
                    daysByRace = state.daysByRace,
                    myId = myId,
                    busy = busy,
                    tag = "finished",
                    onAccept = {},
                    onCancel = {},
                )
                KnowlyButton(
                    text = stringResource(R.string.streak_race_refresh),
                    onClick = { scope.launch { reload() } },
                    variant = KnowlyButtonVariant.Outline,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("streak_race_refresh"),
                )
            }
        }
    }
}

@Composable
private fun RaceSection(
    titleRes: Int,
    races: List<StreakRace>,
    daysByRace: Map<String, List<StreakRaceDay>>,
    myId: AccountId,
    busy: Boolean,
    tag: String,
    onAccept: (StreakRace) -> Unit,
    onCancel: (StreakRace) -> Unit,
) {
    if (races.isEmpty()) return
    KnowlySectionHeader(
        text = stringResource(titleRes),
        modifier = Modifier.testTag("streak_race_section_$tag"),
    )
    for (race in races) {
        StreakRaceCard(
            race = race,
            days = daysByRace[race.id].orEmpty(),
            myId = myId,
            busy = busy,
            onAccept = { onAccept(race) },
            onCancel = { onCancel(race) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateStreakRaceCard(
    friends: List<Friend>,
    busy: Boolean,
    onCreate: (AccountId, Int) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    // Keyed on friend ids, not the list: a reload that only
    // refreshes profile fields must not reset the selection.
    var friendIndex by remember(
        friends.map { it.profile.accountId },
    ) { mutableIntStateOf(0) }
    var durationIndex by remember { mutableIntStateOf(0) }
    KnowlyCard(
        modifier = Modifier.fillMaxWidth().testTag("streak_race_create"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            Text(
                text = stringResource(R.string.streak_race_create_title),
                style = KnowlyTextStyles.CardTitle,
                modifier = Modifier.semantics { heading() },
            )
            if (friends.isEmpty()) {
                Text(
                    text = stringResource(
                        R.string.streak_race_create_no_friends,
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("streak_race_no_friends"),
                )
            } else {
                Text(
                    text = stringResource(R.string.streak_race_create_friend),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
                FlowRow(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    friends.forEachIndexed { index, friend ->
                        val friendId =
                            friend.profile.accountId.value
                        KnowlyChip(
                            text = friend.profile.displayName.ifBlank {
                                friend.profile.username
                            },
                            selected = index == friendIndex,
                            onClick = { friendIndex = index },
                            modifier = Modifier.heightIn(min = 48.dp)
                                .testTag(
                                    "streak_race_friend_$friendId",
                                ),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.streak_race_create_length),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
                KnowlySegmented(
                    options = STREAK_RACE_DURATIONS.map { duration ->
                        pluralStringResource(
                            R.plurals.streak_race_duration_option,
                            duration,
                            duration,
                        )
                    },
                    selectedIndex = durationIndex,
                    onSelect = { durationIndex = it },
                    modifier = Modifier.testTag("streak_race_duration"),
                )
                Text(
                    text = stringResource(R.string.streak_race_create_body),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )
                KnowlyButton(
                    text = if (busy) {
                        stringResource(R.string.streak_race_creating)
                    } else {
                        stringResource(R.string.streak_race_create_button)
                    },
                    onClick = {
                        onCreate(
                            friends[friendIndex].profile.accountId,
                            STREAK_RACE_DURATIONS[durationIndex],
                        )
                    },
                    enabled = !busy,
                    loading = busy,
                    leadingIcon = KnowlyIcons.Flame,
                    modifier = Modifier.heightIn(min = 48.dp)
                        .testTag("streak_race_create_button"),
                )
            }
        }
    }
}

@Composable
private fun StreakRaceCard(
    race: StreakRace,
    days: List<StreakRaceDay>,
    myId: AccountId,
    busy: Boolean,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val opponentName = race.opponent.displayName.ifBlank {
        race.opponent.username
    }
    val summary = remember(race, days) {
        summarizeStreakRaceDays(race, days)
    }
    KnowlyCard(
        modifier = Modifier.fillMaxWidth()
            .testTag("streak_race_card_${race.id}"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = pluralStringResource(
                        R.plurals.streak_race_card_title,
                        race.durationDays,
                        race.durationDays,
                        opponentName,
                    ),
                    style = KnowlyTextStyles.CardTitle,
                    modifier = Modifier.weight(1f),
                )
                KnowlyChip(
                    text = stringResource(
                        when (race.status) {
                            StreakRaceStatus.PENDING ->
                                R.string.streak_race_status_pending
                            StreakRaceStatus.ACTIVE ->
                                R.string.streak_race_status_active
                            StreakRaceStatus.COMPLETED ->
                                R.string.streak_race_status_completed
                            StreakRaceStatus.CANCELLED ->
                                R.string.streak_race_status_cancelled
                        },
                    ),
                    selected = race.status == StreakRaceStatus.ACTIVE,
                )
            }

            when (race.status) {
                StreakRaceStatus.PENDING -> Text(
                    text = stringResource(
                        if (race.iAmChallenged(myId)) {
                            R.string.streak_race_pending_incoming
                        } else {
                            R.string.streak_race_pending_waiting
                        },
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )

                StreakRaceStatus.COMPLETED -> Text(
                    text = when {
                        race.winnerId == null -> stringResource(
                            R.string.streak_race_result_draw,
                        )
                        race.winnerId == myId -> stringResource(
                            R.string.streak_race_result_won,
                        )
                        else -> stringResource(
                            R.string.streak_race_result_lost,
                            opponentName,
                        )
                    },
                    style = KnowlyTextStyles.Meta,
                    modifier = Modifier.testTag(
                        "streak_race_result_${race.id}",
                    ),
                )

                StreakRaceStatus.CANCELLED -> Text(
                    text = stringResource(
                        R.string.streak_race_result_cancelled,
                    ),
                    style = KnowlyTextStyles.Meta,
                    color = palette.mutedForeground,
                )

                StreakRaceStatus.ACTIVE -> Unit
            }

            if (summary != null) {
                PlayerProgress(
                    race = race,
                    summary = summary,
                    playerId = race.playerAId,
                    myId = myId,
                    opponentName = opponentName,
                    studied = summary.aStudied,
                    count = summary.aCount,
                    color = palette.primary,
                )
                PlayerProgress(
                    race = race,
                    summary = summary,
                    playerId = race.playerBId,
                    myId = myId,
                    opponentName = opponentName,
                    studied = summary.bStudied,
                    count = summary.bCount,
                    color = palette.success,
                )
                if (race.status == StreakRaceStatus.ACTIVE) {
                    Text(
                        text = when (val outcome = summary.outcome) {
                            StreakRaceOutcome.Ongoing -> stringResource(
                                if (summary.studiedToday(myId, race)) {
                                    R.string.streak_race_studied_today
                                } else {
                                    R.string.streak_race_not_studied_today
                                },
                            )
                            is StreakRaceOutcome.Draw -> stringResource(
                                R.string.streak_race_draw_pending,
                            )
                            is StreakRaceOutcome.AWon -> stringResource(
                                R.string.streak_race_ahead,
                                if (race.playerAId == myId) {
                                    stringResource(R.string.streak_race_you)
                                } else {
                                    opponentName
                                },
                            )
                            is StreakRaceOutcome.BWon -> stringResource(
                                R.string.streak_race_ahead,
                                if (race.playerBId == myId) {
                                    stringResource(R.string.streak_race_you)
                                } else {
                                    opponentName
                                },
                            )
                        },
                        style = KnowlyTextStyles.Meta,
                        color = palette.mutedForeground,
                        modifier = Modifier.testTag(
                            "streak_race_status_line_${race.id}",
                        ),
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                if (race.iAmChallenged(myId)) {
                    KnowlyButton(
                        text = stringResource(R.string.streak_race_accept),
                        onClick = onAccept,
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .testTag("streak_race_accept_${race.id}"),
                    )
                }
                if (race.status == StreakRaceStatus.PENDING ||
                    race.status == StreakRaceStatus.ACTIVE
                ) {
                    KnowlyButton(
                        text = stringResource(
                            if (race.status == StreakRaceStatus.PENDING &&
                                !race.iAmChallenged(myId)
                            ) {
                                R.string.streak_race_withdraw
                            } else {
                                R.string.streak_race_cancel
                            },
                        ),
                        onClick = onCancel,
                        variant = KnowlyButtonVariant.Outline,
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .testTag("streak_race_cancel_${race.id}"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerProgress(
    race: StreakRace,
    summary: StreakRaceSummary,
    playerId: AccountId,
    myId: AccountId,
    opponentName: String,
    studied: Set<String>,
    count: Int,
    color: Color,
) {
    val palette = LocalKnowlyPalette.current
    val name = if (playerId == myId) {
        stringResource(R.string.streak_race_you)
    } else {
        opponentName
    }
    val description = stringResource(
        R.string.streak_race_days_studied,
        name,
        count,
        race.durationDays,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = KnowlyTextStyles.Meta,
            modifier = Modifier.weight(1f),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.semantics {
                contentDescription = description
            }.testTag("streak_race_dots_${race.id}_${playerId.value}"),
        ) {
            for (key in summary.dayKeys) {
                Box(
                    modifier = Modifier.size(14.dp)
                        .clip(CircleShape)
                        .background(
                            if (key in studied) color else palette.surface2,
                        ),
                )
            }
        }
        Spacer(Modifier.size(KnowlySpacing.Xs))
        Text(
            text = stringResource(
                R.string.streak_race_progress_count,
                count,
                race.durationDays,
            ),
            style = KnowlyTextStyles.Meta,
        )
    }
}
