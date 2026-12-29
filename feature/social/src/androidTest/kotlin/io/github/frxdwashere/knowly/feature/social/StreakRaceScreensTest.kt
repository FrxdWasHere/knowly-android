package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Track AG streak-race surface: create form, incoming/waiting/
 * active/finished sections, day dots, accept/cancel, gated and
 * honest-error states, EN and FIL. Fake transport only — no
 * network.
 */
class StreakRaceScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("acct-me")
    private val ana = SocialProfile(
        AccountId("acct-ana"), "Ana", "ana_10",
    )
    private val zone: ZoneId = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now()
    private val now: Long = System.currentTimeMillis()

    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode()
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        node.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun race(
        id: String,
        a: AccountId,
        b: AccountId,
        status: StreakRaceStatus,
        winner: AccountId? = null,
    ): StreakRace {
        val start = today.minusDays(1)
        val started = if (status == StreakRaceStatus.PENDING) {
            null
        } else {
            start.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        }
        return StreakRace(
            id = id,
            playerAId = a,
            playerBId = b,
            durationDays = 7,
            status = status,
            startedAtEpochMs = started,
            endsAtEpochMs = started?.let {
                start.plusDays(6).atTime(9, 0).atZone(zone)
                    .toInstant().toEpochMilli()
            },
            winnerId = winner,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            opponent = ana,
        )
    }

    private fun transport(): FakeStreakRaceTransport {
        val transport = FakeStreakRaceTransport(
            clock = { now },
            zone = zone,
            profileOf = { id ->
                if (id == ana.accountId) {
                    ana
                } else {
                    SocialProfile(id, "Me", "me")
                }
            },
        )
        // Incoming challenge (I am player B), waiting (I sent),
        // active (both studied yesterday + today: ongoing),
        // finished (I won).
        transport.seedRace(
            race("in-1", ana.accountId, me, StreakRaceStatus.PENDING),
        )
        transport.seedRace(
            race("wait-1", me, ana.accountId, StreakRaceStatus.PENDING),
        )
        transport.seedRace(
            race("act-1", me, ana.accountId, StreakRaceStatus.ACTIVE),
        )
        transport.seedRace(
            race(
                "done-1", me, ana.accountId,
                StreakRaceStatus.COMPLETED, winner = me,
            ),
        )
        for (user in listOf(me, ana.accountId)) {
            for (date in listOf(today.minusDays(1), today)) {
                transport.seedDay(
                    StreakRaceDay(
                        id = "d-${user.value}-$date",
                        raceId = "act-1",
                        userId = user,
                        day = date.toString(),
                        completed = true,
                        completedAtEpochMs = now,
                    ),
                )
            }
        }
        return transport
    }

    private fun repository(
        transport: StreakRaceTransport,
    ) = StreakRaceRepository(
        transport = transport,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { ProfileKind.ACCOUNT },
        sessionProvider = {
            Session(
                accountId = me,
                email = "me@example.com",
                accessToken = "fake-access",
                refreshToken = "fake-refresh",
                expiresAtEpochMs = Long.MAX_VALUE / 2,
                authenticatedAtEpochMs = 0L,
            )
        },
        allowFakeTransportWithoutEvidence = true,
        todayProvider = { today },
        zone = zone,
    )

    private fun setContent(
        repository: StreakRaceRepository?,
        friends: List<Friend> = listOf(
            Friend(ana, FriendshipState.ACCEPTED),
        ),
        locale: Locale = Locale.ENGLISH,
    ) {
        rule.setContent {
            val context = LocalContext.current
            val configuration = Configuration().apply {
                setLocale(locale)
            }
            CompositionLocalProvider(
                LocalContext provides
                    context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(2f, 1f),
            ) {
                KnowlyTheme {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        StreakRacesScreen(
                            repository = repository,
                            friends = friends,
                            studyDays = mapOf(today.toString() to 3),
                        )
                    }
                }
            }
        }
    }

    @Test
    fun sectionsDotsAcceptAndCancel() {
        val transport = transport()
        setContent(repository(transport))
        rule.onNodeWithTag("streak_races_screen").assertExists()
        rule.onNodeWithText("Streak races").assertIsDisplayed()
        rule.onNodeWithTag("streak_race_create").assertExists()
        rule.onNodeWithText("Start a race").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("streak_race_friend_acct-ana")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("streak_race_duration").assertExists()
        rule.onNodeWithTag("streak_race_create_button")
            .performScrollTo().assertIsDisplayed()

        rule.onNodeWithTag("streak_race_section_incoming")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Challenges for you").assertIsDisplayed()
        rule.onNodeWithTag("streak_race_card_in-1").assertExists()
        rule.onNodeWithTag("streak_race_section_waiting").assertExists()
        rule.onNodeWithTag("streak_race_cancel_wait-1").assertExists()
        rule.onNodeWithText("Active races").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("streak_race_dots_act-1_acct-me")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("You studied today — keep it going.")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("streak_race_section_finished").assertExists()
        rule.onNodeWithText("You won the race.").performScrollTo()
            .assertIsDisplayed()

        // Accept the incoming challenge: it becomes active.
        clickNode(rule.onNodeWithTag("streak_race_accept_in-1"))
        rule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                rule.onNodeWithText("Race accepted — the clock is running.")
                    .fetchSemanticsNode()
            }.isSuccess
        }
        rule.onNodeWithTag("streak_race_message")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("streak_race_refresh").assertExists()
        // Cancel the active race.
        clickNode(rule.onNodeWithTag("streak_race_cancel_act-1"))
        rule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                rule.onNodeWithText("Race cancelled.")
                    .fetchSemanticsNode()
            }.isSuccess
        }
    }

    @Test
    fun createSendsChallenge() {
        val transport = FakeStreakRaceTransport(
            clock = { now },
            zone = zone,
            profileOf = { ana },
        )
        setContent(repository(transport))
        // No races yet: honest active-empty line, and Refresh
        // reloads without losing the create form.
        rule.onNodeWithTag("streak_race_active_empty")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("streak_race_refresh"))
        rule.onNodeWithTag("streak_race_create_button").assertExists()
        clickNode(rule.onNodeWithTag("streak_race_create_button"))
        rule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                rule.onNodeWithText(
                    "Streak race sent — 7 days, no misses allowed.",
                ).fetchSemanticsNode()
            }.isSuccess
        }
        rule.onNodeWithTag("streak_race_section_waiting").assertExists()
        assertTrue(transport.requestCount > 0)
    }

    @Test
    fun gatedAndNoFriendsStates() {
        // Gated (no repository), then a transport that hangs,
        // fails, and succeeds on retry: loading, honest error,
        // and the empty ready state in one surface.
        val gate = CompletableDeferred<Unit>()
        var attempts = 0
        val flaky = object : StreakRaceTransport {
            override suspend fun myStreakRaces(
                me: AccountId,
                status: StreakRaceStatus?,
                accessToken: String,
            ): List<StreakRace> {
                attempts++
                if (attempts == 1) {
                    gate.await()
                    throw SocialException(SocialFailure.UNKNOWN)
                }
                return emptyList()
            }

            override suspend fun createStreakRace(
                me: AccountId,
                friendId: AccountId,
                durationDays: Int,
                accessToken: String,
            ): StreakRace =
                throw SocialException(SocialFailure.UNKNOWN)

            override suspend fun streakRace(
                me: AccountId,
                raceId: String,
                accessToken: String,
            ): StreakRace =
                throw SocialException(SocialFailure.UNKNOWN)

            override suspend fun acceptStreakRace(
                me: AccountId,
                raceId: String,
                accessToken: String,
            ): StreakRace =
                throw SocialException(SocialFailure.UNKNOWN)

            override suspend fun cancelStreakRace(
                me: AccountId,
                raceId: String,
                accessToken: String,
            ): StreakRace =
                throw SocialException(SocialFailure.UNKNOWN)

            override suspend fun streakRaceDays(
                me: AccountId,
                raceId: String,
                accessToken: String,
            ): List<StreakRaceDay> =
                throw SocialException(SocialFailure.UNKNOWN)

            override suspend fun markRaceDayStudied(
                me: AccountId,
                raceId: String,
                day: String,
                accessToken: String,
            ): StreakRaceDay =
                throw SocialException(SocialFailure.UNKNOWN)

            override suspend fun completeStreakRace(
                me: AccountId,
                raceId: String,
                winnerId: AccountId?,
                accessToken: String,
            ): StreakRace =
                throw SocialException(SocialFailure.UNKNOWN)
        }
        var current by mutableStateOf<StreakRaceRepository?>(null)
        rule.setContent {
            KnowlyTheme {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                ) {
                    StreakRacesScreen(
                        repository = current,
                        friends = listOf(
                            Friend(ana, FriendshipState.ACCEPTED),
                        ),
                        studyDays = emptyMap(),
                    )
                }
            }
        }
        rule.onNodeWithTag("streak_races_screen").assertExists()
        rule.onNodeWithTag("streak_race_gated").assertIsDisplayed()
        rule.onNodeWithText("Sign in to race").assertIsDisplayed()

        current = repository(flaky)
        rule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                rule.onNodeWithTag("streak_race_loading")
                    .fetchSemanticsNode()
            }.isSuccess
        }
        rule.onNodeWithTag("streak_race_loading").assertIsDisplayed()

        gate.complete(Unit)
        rule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                rule.onNodeWithTag("streak_race_error")
                    .fetchSemanticsNode()
            }.isSuccess
        }
        rule.onNodeWithTag("streak_race_error")
            .performScrollTo().assertIsDisplayed()
        // Retry recovers to the empty ready state.
        clickNode(rule.onNodeWithText("Try again"))
        rule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                rule.onNodeWithTag("streak_race_active_empty")
                    .fetchSemanticsNode()
            }.isSuccess
        }
        rule.onNodeWithTag("streak_race_refresh").assertExists()
        assertEquals(2, attempts)
    }

    @Test
    fun noFriendsAndFilipino() {
        setContent(
            repository(transport()),
            friends = emptyList(),
            locale = Locale.forLanguageTag("fil"),
        )
        rule.onNodeWithText("Mga streak race").assertIsDisplayed()
        rule.onNodeWithTag("streak_race_no_friends")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mga hamon para sa iyo")
            .performScrollTo().assertIsDisplayed()
        assertEquals("fil", Locale.forLanguageTag("fil").language)
    }
}
