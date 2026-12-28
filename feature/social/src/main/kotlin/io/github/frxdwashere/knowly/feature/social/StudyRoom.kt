package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId

/**
 * Study-room domain + pure logic (Track AB), mirroring web
 * `1f31f7c` (`src/lib/social/types.ts` StudyRoom/StudyRoomMember,
 * `src/lib/social/study-room-logic.ts`, `study-rooms.ts`,
 * `src/components/social/study-rooms-hub.tsx` +
 * `study-room-pane.tsx`).
 *
 * A study room is co-study presence + a shared focus timer, NOT a
 * quiz and NOT a chat: web has no in-room messages (chat is the
 * separate DM/group surface). Anyone signed in can browse open
 * rooms and join from the list or by the 6-char code; joining goes
 * through the `join_study_room_by_code` RPC, whose identity check
 * (`auth.uid() IS NULL OR p_user_id <> auth.uid()` raises) was
 * verified by the 2026-12-27 anon probe — Android still only ever
 * sends its own session id.
 *
 * The shared timer is one server timestamp (`focus_started_at`)
 * plus the room's `focus_minutes`; every member derives the same
 * Pomodoro cycle (focus, 5-minute break, focus…) locally, so no
 * broadcast is needed and a late joiner lands mid-cycle correctly.
 * Presence is the member row's `last_seen` heartbeat (60s while the
 * room is open; older than 3 minutes renders away), optionally
 * sharpened by realtime presence when the private channel joins —
 * never invented when it does not.
 */

enum class StudyRoomStatus {
    OPEN,
    CLOSED,

    /** Server sent a status this client does not know; shown as-is. */
    UNKNOWN,
    ;

    companion object {
        fun fromWire(value: String?): StudyRoomStatus = when (value) {
            "open" -> OPEN
            "closed" -> CLOSED
            else -> UNKNOWN
        }
    }
}

/** One `study_room_members` row (web `StudyRoomMember`). */
data class StudyRoomMember(
    val roomId: String,
    val userId: AccountId,
    val displayName: String,
    /** "What are you studying" presence text, ≤ 200 chars. */
    val studying: String = "",
    val joinedAtEpochMs: Long = 0L,
    /** Heartbeat while the room is open; 0 = never seen (away). */
    val lastSeenEpochMs: Long = 0L,
) {
    fun isAway(nowMs: Long): Boolean = isStudyMemberAway(lastSeenEpochMs, nowMs)

    /** Web `studyingLabel`: empty renders "Just studying" (UI copy). */
    val studyingOrNull: String? get() = studying.trim().takeIf { it.isNotEmpty() }
}

/** Heartbeat interval while the room screen is open (web). */
const val STUDY_HEARTBEAT_INTERVAL_MS: Long = 60_000

/** A member is away when their last heartbeat is older than this. */
const val STUDY_AWAY_AFTER_MS: Long = 3 * 60_000

/** Rooms hold at most 30 members (web cap; RPC enforces it too). */
const val STUDY_ROOM_MEMBER_CAP: Int = 30

const val STUDY_ROOM_TITLE_MAX_LENGTH: Int = 100
const val STUDYING_MAX_LENGTH: Int = 200
const val FOCUS_MINUTES_MIN: Int = 5
const val FOCUS_MINUTES_MAX: Int = 120

/** Fixed break between focus blocks (web feature 140; no DB column). */
const val FOCUS_BREAK_MINUTES: Int = 5

/** Focus lengths the create form offers (web hub FOCUS_OPTIONS). */
val STUDY_FOCUS_OPTIONS: List<Int> =
    listOf(5, 10, 15, 25, 30, 45, 50, 60, 90, 120)

/** Web `validateStudyRoomTitle`: 1–100 chars after trimming. */
fun validateStudyRoomTitle(raw: String): String? =
    raw.trim().takeIf {
        it.isNotEmpty() && it.length <= STUDY_ROOM_TITLE_MAX_LENGTH
    }

/** Web `validateFocusMinutes`: whole minutes, 5–120. */
fun validateFocusMinutes(minutes: Int): Int? =
    minutes.takeIf { it in FOCUS_MINUTES_MIN..FOCUS_MINUTES_MAX }

/** Web `validateStudyingText`: trimmed, ≤ 200 chars, empty allowed. */
fun validateStudyingText(raw: String): String? =
    raw.trim().takeIf { it.length <= STUDYING_MAX_LENGTH }

/**
 * Web `isMemberAway`: unparseable/never-seen (0) is away; strictly
 * older than [STUDY_AWAY_AFTER_MS] is away (exactly 3:00 is not).
 */
fun isStudyMemberAway(lastSeenEpochMs: Long, nowMs: Long): Boolean =
    lastSeenEpochMs <= 0L || nowMs - lastSeenEpochMs > STUDY_AWAY_AFTER_MS

/**
 * Members for the room view (web `sortRoomMembers`): people here
 * first, then away members, each group in join order.
 */
fun sortStudyRoomMembers(
    members: List<StudyRoomMember>,
    nowMs: Long,
): List<StudyRoomMember> = members.sortedWith(
    compareBy<StudyRoomMember> { it.isAway(nowMs) }
        .thenBy { it.joinedAtEpochMs }
        .thenBy { it.userId.value },
)

/**
 * Who hosts next when the host leaves cleanly (web `pickNextHost`,
 * feature 140): earliest-joined member still here, falling back to
 * the earliest joiner of all when everyone is away. Null when
 * nobody is left — then the room closes instead.
 */
fun pickNextStudyHost(
    members: List<StudyRoomMember>,
    currentHostId: AccountId,
    nowMs: Long,
): StudyRoomMember? {
    val candidates = members.filter { it.userId != currentHostId }
    if (candidates.isEmpty()) return null
    val present = candidates.filter { !it.isAway(nowMs) }
    val pool = present.ifEmpty { candidates }
    return pool.minWithOrNull(
        compareBy<StudyRoomMember> { it.joinedAtEpochMs }
            .thenBy { it.userId.value },
    )
}

/**
 * Who may claim hosting from an away/crashed host (web
 * `pickNextStudyRoomHost`, Item 75): only the earliest-joined
 * member who is still here — no away fallback, a room of ghosts
 * stays unclaimed rather than handing hosting to an absent member.
 */
fun pickClaimableStudyHost(
    members: List<StudyRoomMember>,
    hostId: AccountId,
    nowMs: Long,
): AccountId? = members
    .filter { it.userId != hostId && !it.isAway(nowMs) }
    .minWithOrNull(
        compareBy<StudyRoomMember> { it.joinedAtEpochMs }
            .thenBy { it.userId.value },
    )?.userId

enum class FocusCyclePhase { FOCUS, BREAK }

/** Where a room is in its focus/break cycle (web `FocusCycleState`). */
data class FocusCycleState(
    val phase: FocusCyclePhase,
    /** 0-based: how many focus blocks have already finished. */
    val cycleIndex: Int,
    /** When the current phase ends (epoch ms). */
    val endsAtEpochMs: Long,
    /** Milliseconds left in the current phase, clamped ≥ 0. */
    val remainingMs: Long,
    /** Length of the current phase, for the progress bar. */
    val phaseTotalMs: Long,
) {
    /** Elapsed fraction of the current phase, 0f–1f. */
    val progress: Float
        get() = if (phaseTotalMs <= 0L) {
            0f
        } else {
            (1f - remainingMs.toFloat() / phaseTotalMs.toFloat())
                .coerceIn(0f, 1f)
        }
}

/**
 * Pomodoro cycle state from the room row (web `focusCycleState`):
 * cycles of [StudyRoom.focusMinutes] + [FOCUS_BREAK_MINUTES] run
 * from the single [StudyRoom.focusStartedAtEpochMs] timestamp, so
 * every member computes the same countdown. Null until the host
 * starts the first block. A start time in the future (clock skew)
 * clamps to elapsed 0 — the block simply has not ticked yet.
 */
fun focusCycleState(room: StudyRoom, nowMs: Long): FocusCycleState? {
    val startedMs = room.focusStartedAtEpochMs ?: return null
    if (startedMs <= 0L) return null
    val focusMs = room.focusMinutes * 60_000L
    val breakMs = FOCUS_BREAK_MINUTES * 60_000L
    val cycleMs = focusMs + breakMs
    if (cycleMs <= 0L) return null
    val elapsed = maxOf(0L, nowMs - startedMs)
    val cycleIndex = (elapsed / cycleMs).toInt()
    val within = elapsed % cycleMs
    return if (within < focusMs) {
        val endsAt = startedMs + cycleIndex * cycleMs + focusMs
        FocusCycleState(
            phase = FocusCyclePhase.FOCUS,
            cycleIndex = cycleIndex,
            endsAtEpochMs = endsAt,
            remainingMs = maxOf(0L, endsAt - nowMs),
            phaseTotalMs = focusMs,
        )
    } else {
        val endsAt = startedMs + (cycleIndex + 1) * cycleMs
        FocusCycleState(
            phase = FocusCyclePhase.BREAK,
            cycleIndex = cycleIndex,
            endsAtEpochMs = endsAt,
            remainingMs = maxOf(0L, endsAt - nowMs),
            phaseTotalMs = breakMs,
        )
    }
}

/** "24:59" rendering of a remaining duration (web, ceil to seconds). */
fun formatFocusRemaining(remainingMs: Long): String {
    val totalSeconds = maxOf(0L, (remainingMs + 999L) / 1000L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/**
 * What a room's close posts to the activity feed (web `RoomRecap`):
 * whole focus minutes actually run (completed blocks + the partial
 * block in progress; breaks never count) and who was still here.
 */
data class StudyRoomRecap(
    val roomTitle: String,
    val totalFocusMinutes: Int,
    val focusedNames: List<String>,
    val presentCount: Int,
    val memberCount: Int,
) {
    /** Web `buildRoomRecapEvent`: study_room_recap, score = minutes. */
    fun activityEvent(): NewActivityEvent = NewActivityEvent(
        actionType = "study_room_recap",
        deckTitle = roomTitle,
        score = totalFocusMinutes,
    )
}

fun buildStudyRoomRecap(
    room: StudyRoom,
    members: List<StudyRoomMember>,
    nowMs: Long,
): StudyRoomRecap {
    var totalFocusMinutes = 0
    val startedMs = room.focusStartedAtEpochMs
    if (startedMs != null && startedMs > 0L) {
        val focusMs = room.focusMinutes * 60_000L
        val cycleMs = focusMs + FOCUS_BREAK_MINUTES * 60_000L
        if (cycleMs > 0L) {
            val elapsed = maxOf(0L, nowMs - startedMs)
            val fullCycles = elapsed / cycleMs
            val within = elapsed % cycleMs
            totalFocusMinutes =
                ((fullCycles * focusMs + minOf(within, focusMs)) / 60_000L)
                    .toInt()
        }
    }
    val present = members.filter { !it.isAway(nowMs) }
    return StudyRoomRecap(
        roomTitle = room.title,
        totalFocusMinutes = totalFocusMinutes,
        focusedNames = present.map { it.displayName },
        presentCount = present.size,
        memberCount = members.size,
    )
}

/** Open rooms, newest first (web `sortOpenRooms`). */
fun sortOpenStudyRooms(rooms: List<StudyRoom>): List<StudyRoom> =
    rooms.sortedWith(
        compareByDescending<StudyRoom> { it.createdAtEpochMs }
            .thenBy { it.id },
    )
