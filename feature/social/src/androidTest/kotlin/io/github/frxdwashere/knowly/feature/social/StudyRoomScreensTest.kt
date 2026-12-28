package io.github.frxdwashere.knowly.feature.social

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.identity.AccountId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Track AB study-room surfaces: gated/hub/detail states render
 * honestly (create + join-by-code + open list; shared timer,
 * members/presence, leave/close; no in-room chat), in EN and
 * FIL. Fixture state only — no network.
 */
class StudyRoomScreensTest {

    @get:Rule
    val rule = createComposeRule()

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val now = 1_700_000_000_000L

    private val room = StudyRoom(
        id = "room-1",
        title = "Bio review",
        kind = RoomKind.STUDY,
        hostId = me,
        memberIds = listOf(me, friend),
        code = "K7M2Q9",
        focusMinutes = 25,
        status = StudyRoomStatus.OPEN,
        statusWire = "open",
        createdAtEpochMs = now,
    )

    private fun member(
        user: AccountId,
        name: String,
        joined: Long,
        lastSeen: Long = now,
        studying: String = "",
    ) = StudyRoomMember(
        roomId = "room-1",
        userId = user,
        displayName = name,
        studying = studying,
        joinedAtEpochMs = joined,
        lastSeenEpochMs = lastSeen,
    )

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

    private fun setContent(
        state: StudyRoomsUiState,
        callbacks: StudyRoomsCallbacks = StudyRoomsCallbacks(),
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
                LocalContext provides
                    context.createConfigurationContext(configuration),
                LocalConfiguration provides configuration,
                LocalDensity provides Density(2f, fontScale),
            ) {
                KnowlyTheme {
                    StudyRoomsScreen(
                        state = state,
                        callbacks = callbacks,
                        nowMs = now,
                    )
                }
            }
        }
    }

    @Test
    fun gatedStateIsHonest() {
        setContent(StudyRoomsUiState(gateOpen = false))
        rule.onNodeWithTag("study_room_gated_banner").assertIsDisplayed()
        rule.onNodeWithText("Sign in to use study rooms").assertIsDisplayed()
    }

    @Test
    fun hubCreateJoinAndOpenList() {
        var created: Pair<String, Int>? = null
        var joinedCode: String? = null
        var joinedListed: String? = null
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                rooms = listOf(room),
                myAccountId = me,
            ),
            StudyRoomsCallbacks(
                onCreateRoom = { title, minutes ->
                    created = title to minutes
                },
                onJoinByCode = { joinedCode = it },
                onJoinListedRoom = { joinedListed = it.id },
            ),
        )
        rule.onNodeWithText("Create a room").performScrollTo()
            .assertIsDisplayed()
        // Create needs a title first.
        rule.onNodeWithTag("study_room_create_button")
            .performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("study_room_title_field")
            .performScrollTo().performTextInput("Chem cram")
        clickNode(rule.onNodeWithTag("study_room_focus_45"))
        clickNode(rule.onNodeWithTag("study_room_create_button"))
        assertEquals("Chem cram" to 45, created)

        rule.onNodeWithText("Join a room").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("study_room_code_field")
            .performScrollTo().performTextInput("K7M-2Q9")
        clickNode(rule.onNodeWithTag("study_room_join_button"))
        assertEquals("K7M-2Q9", joinedCode)

        rule.onNodeWithText("Open rooms (1)").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("study_room_room-1").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Focus not started").assertIsDisplayed()
        val joinButton = rule.onNodeWithTag("study_room_join_room-1")
        val bounds = joinButton.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "join height ${bounds.height}px < 48dp",
            bounds.height >= 96f,
        )
        clickNode(joinButton)
        assertEquals("room-1", joinedListed)
    }

    @Test
    fun hubJoinErrorsAreSpecific() {
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                joinError = StudyRoomJoinError.NOT_FOUND,
                myAccountId = me,
            ),
        )
        rule.onNodeWithText("No study room uses that code.")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun detailTimerMembersAndHostActions() {
        var started = false
        var left = false
        var closed = false
        val running = room.copy(
            focusStartedAtEpochMs = now - 10 * 60_000L,
        )
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = StudyRoomDetailState(
                    room = running,
                    members = listOf(
                        member(me, "Me", joined = 0L, studying = "Bio"),
                        member(
                            friend, "Friend", joined = 1L,
                            lastSeen = 0L,
                        ),
                    ),
                    presentUserIds = setOf(me.value),
                    realtimeStatus = RealtimeStatus.JOINED,
                ),
            ),
            StudyRoomsCallbacks(
                onStartFocus = { started = true },
                onLeaveRoom = { left = true },
                onCloseRoom = { closed = true },
            ),
        )
        rule.onNodeWithText("Bio review").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithTag("study_room_realtime_joined")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Shared focus timer").performScrollTo()
            .assertIsDisplayed()
        // 25-minute block, 10 minutes in: 15:00 left for everyone.
        rule.onNodeWithTag("study_room_timer_countdown")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("15:00").assertIsDisplayed()
        clickNode(rule.onNodeWithTag("study_room_timer_restart_button"))
        assertTrue(started)

        rule.onNodeWithText("In this room (2/30)").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Me (you) · host").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Online now").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Away").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("Just studying").performScrollTo()
            .assertIsDisplayed()

        clickNode(rule.onNodeWithTag("study_room_close_button"))
        assertTrue(closed)
        clickNode(rule.onNodeWithTag("study_room_leave_button"))
        assertTrue(left)
    }

    @Test
    fun detailIdleTimerWaitsForHostAndBreakPhase() {
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = friend,
                openRoom = StudyRoomDetailState(
                    room = room,
                    members = listOf(
                        member(me, "Me", joined = 0L),
                        member(friend, "Friend", joined = 1L),
                    ),
                ),
            ),
        )
        rule.onNodeWithText("25:00").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Waiting for the host to start the timer.")
            .assertIsDisplayed()
        // Non-host gets leave, never close.
        rule.onNodeWithTag("study_room_leave_button").performScrollTo()
            .assertIsDisplayed().assertIsEnabled()
        rule.onNodeWithTag("study_room_close_button").assertDoesNotExist()
    }

    @Test
    fun detailBreakPhaseAndClosedRoom() {
        val onBreak = room.copy(
            focusStartedAtEpochMs = now - 27 * 60_000L,
        )
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = StudyRoomDetailState(
                    room = onBreak,
                    members = listOf(member(me, "Me", joined = 0L)),
                ),
            ),
        )
        // 25 focus + 2 into the 5-minute break: 3:00 left.
        rule.onNodeWithText("3:00").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun closedRoomIsHonest() {
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = StudyRoomDetailState(
                    room = room.copy(
                        status = StudyRoomStatus.CLOSED,
                        statusWire = "closed",
                    ),
                ),
            ),
        )
        rule.onNodeWithTag("study_room_closed_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("This room is closed").assertIsDisplayed()
    }

    @Test
    fun filipinoHubAndDetail() {
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                rooms = listOf(room),
                myAccountId = me,
            ),
            locale = Locale.forLanguageTag("fil"),
        )
        rule.onNodeWithText("Mga study room").assertIsDisplayed()
        // Title and button share the FIL text; assert by tag.
        rule.onNodeWithTag("study_room_create_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_create_button")
            .performScrollTo().assertIsDisplayed()
        // Title and button share the FIL text; assert by tag.
        rule.onNodeWithTag("study_room_join_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_join_button")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Mga bukas na room (1)").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun filipinoDetailAtLargeText() {
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = StudyRoomDetailState(
                    room = room.copy(
                        focusStartedAtEpochMs = now - 10 * 60_000L,
                    ),
                    members = listOf(
                        member(me, "Me", joined = 0L),
                        member(friend, "Friend", joined = 1L),
                    ),
                ),
            ),
            locale = Locale.forLanguageTag("fil"),
            fontScale = 2f,
        )
        rule.onNodeWithText("Shared focus timer").performScrollTo()
            .assertIsDisplayed()
        rule.onNodeWithText("15:00").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_leave_button").performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun hubLoadingErrorAndRetryStates() {
        var retried = false
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                loading = true,
                loadError = true,
                actionError = true,
            ),
            StudyRoomsCallbacks(onRetry = { retried = true }),
        )
        rule.onNodeWithTag("study_rooms_screen").assertIsDisplayed()
        rule.onNodeWithTag("study_room_action_error_banner")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_loading")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_error_banner")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("study_room_retry_button"))
        assertTrue(retried)
        rule.onNodeWithTag("study_room_create_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_join_card")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hubEmptyOpenListIsHonest() {
        setContent(
            StudyRoomsUiState(gateOpen = true, myAccountId = me),
        )
        rule.onNodeWithTag("study_rooms_empty")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun detailIdleStudyingAndEmptyMembers() {
        var backed = false
        var started = false
        var refreshed = false
        var saved: String? = null
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = StudyRoomDetailState(
                    room = room,
                    loading = true,
                    actionError = true,
                    realtimeStatus = RealtimeStatus.JOINING,
                ),
            ),
            StudyRoomsCallbacks(
                onBack = { backed = true },
                onStartFocus = { started = true },
                onRefreshRoom = { refreshed = true },
                onSaveStudying = { saved = it },
            ),
        )
        rule.onNodeWithTag("study_room_detail_title")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_detail_loading")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_detail_action_error")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_realtime_joining")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_timer_card")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("study_room_timer_start_button"))
        assertTrue(started)
        rule.onNodeWithTag("study_room_studying_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_studying_field")
            .performScrollTo().performTextInput("Bio ch 7")
        clickNode(
            rule.onNodeWithTag("study_room_studying_save_button"),
        )
        assertEquals("Bio ch 7", saved)
        rule.onNodeWithTag("study_room_members_empty")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("study_room_refresh_button"))
        assertTrue(refreshed)
        clickNode(rule.onNodeWithTag("study_room_back_button"))
        assertTrue(backed)
    }

    @Test
    fun detailHostAwayClaimAndUnavailableRealtime() {
        var claimed = false
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = friend,
                openRoom = StudyRoomDetailState(
                    room = room.copy(
                        focusStartedAtEpochMs = now - 10 * 60_000L,
                    ),
                    members = listOf(
                        member(me, "Me", joined = 0L, lastSeen = 0L),
                        member(friend, "Friend", joined = 1L),
                    ),
                    realtimeStatus = RealtimeStatus.UNAVAILABLE,
                ),
            ),
            StudyRoomsCallbacks(onClaimHost = { claimed = true }),
        )
        rule.onNodeWithTag("study_room_realtime_unavailable")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_host_away_card")
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("study_room_timer_progress")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("study_room_claim_button"))
        assertTrue(claimed)
    }

    @Test
    fun detailLoadErrorOffersRefresh() {
        var refreshed = false
        setContent(
            StudyRoomsUiState(
                gateOpen = true,
                myAccountId = me,
                openRoom = StudyRoomDetailState(
                    room = room,
                    loadError = true,
                ),
            ),
            StudyRoomsCallbacks(
                onRefreshRoom = { refreshed = true },
            ),
        )
        rule.onNodeWithTag("study_room_detail_error_banner")
            .performScrollTo().assertIsDisplayed()
        clickNode(rule.onNodeWithTag("study_room_refresh_button"))
        assertTrue(refreshed)
    }
}
