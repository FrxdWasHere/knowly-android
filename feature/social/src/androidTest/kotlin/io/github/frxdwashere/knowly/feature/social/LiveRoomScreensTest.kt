package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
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
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Track R live-room surfaces: gated/list/detail/create states render
 * honestly (no join-by-code form, presence only when realtime
 * joined), in EN and FIL. Fixture state only — no network.
 */
class LiveRoomScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")

    private val room = LiveRoom(
        id = "room-1",
        code = "K7M2Q9",
        hostId = me,
        deckTitle = "Biology",
        questionCount = 10,
        currentQuestionIndex = 2,
        status = LiveRoomStatus.ACTIVE,
        statusWire = "active",
        createdAtEpochMs = 100L,
    )

    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        // Semantics click: touch injection can land on a neighbouring
        // row for fold-clipped nodes (notebook dialog fix 69c8072).
        node.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun setContent(
        state: LiveRoomsUiState,
        callbacks: LiveRoomsCallbacks = LiveRoomsCallbacks(),
        locale: Locale = Locale.ENGLISH,
        fontScale: Float = 1f,
    ) {
        rule.setContent {
            val context = LocalContext.current
            val configuration = Configuration().apply {
                setLocale(locale)
                this.fontScale = fontScale
            }
            CompositionLocalProvider(
                // Shell locale seam: stringResource reads the
                // configuration context, not LocalConfiguration
                // alone (values-fil would never load otherwise).
                LocalContext provides
                    context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(2f, fontScale),
            ) {
                KnowlyTheme {
                    LiveRoomsScreen(state = state, callbacks = callbacks)
                }
            }
        }
    }

    @Test
    fun gatedStateIsHonest() {
        setContent(LiveRoomsUiState(gateOpen = false))
        rule.onNodeWithTag("live_room_gated_banner").assertIsDisplayed()
        rule.onNodeWithText("Sign in to use live rooms").assertIsDisplayed()
    }

    @Test
    fun listShowsRoomAndUnavailableJoinAndCreate() {
        var opened: String? = null
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                rooms = listOf(room),
                myAccountId = me,
            ),
            LiveRoomsCallbacks(onOpenRoom = { opened = it }),
        )
        rule.onNodeWithTag("live_room_join_unavailable_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_create_unavailable_banner")
            .performScrollTo().assertIsDisplayed()
        val card = rule.onNodeWithTag("live_room_room-1")
        card.performScrollTo().assertIsDisplayed()
        // 48dp minimum touch target (density 2f => 96px).
        val bounds = card.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "card height ${bounds.height}px < 48dp",
            bounds.height >= 96f,
        )
        clickNode(card)
        assertEquals("room-1", opened)
    }

    @Test
    fun emptyAndErrorStatesRender() {
        var retried = false
        setContent(
            LiveRoomsUiState(gateOpen = true, loadError = true),
            LiveRoomsCallbacks(onRetry = { retried = true }),
        )
        rule.onNodeWithTag("live_room_error_banner")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_room_retry_button"))
        assertTrue(retried)
    }

    @Test
    fun detailJoinedShowsPresenceAndQuestionBroadcast() {
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = LiveRoomDetailState(
                    room = room,
                    players = listOf(
                        LiveRoomPlayer(
                            id = "p1", roomId = room.id, userId = me,
                            displayName = "Me", score = 25,
                            correctCount = 2, joinedAtEpochMs = 1L,
                        ),
                        LiveRoomPlayer(
                            id = "p2", roomId = room.id, userId = friend,
                            displayName = "Friend", score = 10,
                            correctCount = 1, joinedAtEpochMs = 2L,
                        ),
                    ),
                    presentUserIds = setOf(me.value, friend.value),
                    presentNames = listOf("Friend"),
                    realtimeStatus = RealtimeStatus.JOINED,
                    broadcastQuestionIndex = 3,
                ),
            ),
        )
        rule.onNodeWithTag("live_room_code").assertIsDisplayed()
        rule.onNodeWithText("K7M-2Q9").assertIsDisplayed()
        rule.onNodeWithTag("live_room_question_progress")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Question 3 of 10").assertIsDisplayed()
        rule.onNodeWithTag("live_room_question_starting")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_realtime_joined_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Here now: Friend", substring = true)
            .assertIsDisplayed()
        rule.onNodeWithTag("live_room_player_acct-friend")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun detailUnavailableHidesPresenceAndOffersRefresh() {
        var refreshed = false
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = LiveRoomDetailState(
                    room = room,
                    players = listOf(
                        LiveRoomPlayer(
                            id = "p2", roomId = room.id, userId = friend,
                            displayName = "Friend", score = 10,
                            correctCount = 1, joinedAtEpochMs = 2L,
                        ),
                    ),
                    // Stale presence must not render as away/online.
                    presentUserIds = setOf(friend.value),
                    realtimeStatus = RealtimeStatus.UNAVAILABLE,
                ),
            ),
            LiveRoomsCallbacks(onRefreshRoom = { refreshed = true }),
        )
        rule.onNodeWithTag("live_room_realtime_unavailable_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Away").assertDoesNotExist()
        rule.onNodeWithText("Here now").assertDoesNotExist()
        clickNode(rule.onNodeWithTag("live_room_refresh_button"))
        assertTrue(refreshed)
    }

    @Test
    fun createFormPicksDeckAndSendsChosenQuestionCount() {
        var createdCount: Int? = null
        var selectedDeck: String? = null
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                deckOptions = listOf(
                    LiveRoomDeckOption("deck-1", "Biology", 12, 14),
                    LiveRoomDeckOption("deck-2", "Flashcards", 0, 9),
                ),
                selectedDeckId = "deck-1",
            ),
            LiveRoomsCallbacks(
                onSelectDeck = { selectedDeck = it },
                onCreateRoom = { createdCount = it },
            ),
        )
        rule.onNodeWithTag("live_room_create_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_deck_deck-1")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("12 raceable questions", substring = true)
            .assertIsDisplayed()
        rule.onNodeWithTag("live_room_create_count")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_room_deck_deck-2"))
        assertEquals("deck-2", selectedDeck)
        clickNode(rule.onNodeWithTag("live_room_create_button"))
        assertEquals(10, createdCount) // web default
    }

    @Test
    fun createFormShowsNoEligibleAndSnapshotErrors() {
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                deckOptions = listOf(
                    LiveRoomDeckOption("deck-2", "Flashcards", 0, 9),
                ),
                selectedDeckId = "deck-2",
                createError = LiveRoomCreateError.SNAPSHOT_FAILED,
            ),
        )
        rule.onNodeWithTag("live_room_create_no_eligible")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_create_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(
            "The deck could not be prepared",
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun createFormFilipinoPickerRenders() {
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                deckOptions = listOf(
                    LiveRoomDeckOption("deck-1", "Biology", 12, 14),
                ),
                selectedDeckId = "deck-1",
            ),
            locale = Locale.forLanguageTag("fil"),
        )
        rule.onNodeWithText("Pumili ng deck")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("12 tanong na maiuunahan", substring = true)
            .assertIsDisplayed()
        // "Gumawa ng room" is both the card title and the button;
        // assert the button by tag instead of ambiguous text.
        rule.onNodeWithTag("live_room_create_button")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun filipinoListRendersAt200Percent() {
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                rooms = listOf(room),
                myAccountId = me,
            ),
            locale = Locale.forLanguageTag("fil"),
            fontScale = 2f,
        )
        // 200% FIL: scroll the title into the viewport before
        // measuring (fold-clipped header pattern, hero fix).
        rule.onNodeWithText("Mga live room")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_join_unavailable_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_room-1")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun loadingAndActionErrorRender() {
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                loading = true,
                actionError = true,
                myAccountId = me,
            ),
        )
        rule.onNodeWithTag("live_rooms_screen").assertIsDisplayed()
        rule.onNodeWithTag("live_room_action_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_loading")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun detailErrorJoiningAndEmptyPlayersRender() {
        var closed = false
        var refreshed = false
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = LiveRoomDetailState(
                    room = room,
                    players = emptyList(),
                    realtimeStatus = RealtimeStatus.JOINING,
                    loadError = true,
                ),
            ),
            LiveRoomsCallbacks(
                onCloseRoom = { closed = true },
                onRefreshRoom = { refreshed = true },
            ),
        )
        rule.onNodeWithTag("live_room_detail_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_detail_error_banner")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_room_detail_retry_button"))
        assertTrue(refreshed)
        rule.onNodeWithTag("live_room_realtime_joining_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_players_empty")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("live_room_back_button"))
        assertTrue(closed)
    }

    @Test
    fun detailLoadingRenders() {
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = LiveRoomDetailState(
                    room = room,
                    loading = true,
                ),
            ),
        )
        rule.onNodeWithTag("live_room_detail_loading")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun createPickFirstClampedAndEmptyStatesRender() {
        val option = LiveRoomDeckOption(
            deckId = "deck-1", title = "Biology",
            eligibleCount = 3, totalCount = 5,
        )
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                deckOptions = listOf(option),
            ),
        )
        rule.onNodeWithTag("live_rooms_empty")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("live_room_create_pick_first")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun createClampedPoolIsDisclosed() {
        val option = LiveRoomDeckOption(
            deckId = "deck-1", title = "Biology",
            eligibleCount = 3, totalCount = 5,
        )
        setContent(
            LiveRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                deckOptions = listOf(option),
                selectedDeckId = "deck-1",
            ),
        )
        // Default count is 10, pool is 3: clamp is disclosed.
        rule.onNodeWithTag("live_room_create_clamped")
            .performScrollTo().assertIsDisplayed()
    }
}
