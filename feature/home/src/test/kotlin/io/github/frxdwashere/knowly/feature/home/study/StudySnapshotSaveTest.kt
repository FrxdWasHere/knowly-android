package io.github.frxdwashere.knowly.feature.home.study

import androidx.lifecycle.SavedStateHandle
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionPhase
import io.github.frxdwashere.knowly.core.domain.SessionState
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import java.lang.reflect.Proxy
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the study-session save-path perf slice: draft
 * edits must not re-encode/hash the whole snapshot per keystroke, and
 * committed/pending answers must still be in saved state synchronously
 * (process-death recovery) before any repository ack.
 */
class StudySnapshotSaveTest {

    private fun question(id: String) =
        Question(id = QuestionId(id), type = QuestionType.MULTIPLE_CHOICE, question = "Q $id", answer = "A")

    // -- QuestionListHashCache -------------------------------------------

    @Test fun hashCacheComputesOncePerListInstance() {
        val cache = QuestionListHashCache()
        val questions = (1..500).map { question("q$it") }
        val expected = questionListHash(questions)
        repeat(100) { assertEquals(expected, cache.hashFor(questions)) }
        assertEquals(1, cache.computations)
        // A different instance (even with equal content) recomputes and
        // still yields the same hash, so the ViewModel key is stable.
        assertEquals(expected, cache.hashFor(questions.toList()))
        assertEquals(2, cache.computations)
        // A different question set yields a different hash.
        val other = (1..500).map { question("other$it") }
        assertTrue(cache.hashFor(other) != expected)
    }

    // -- SnapshotSaveCoalescer -------------------------------------------

    @Test fun coalescerDebouncesABurstIntoOneSave() {
        val coalescer = SnapshotSaveCoalescer(debounceMs = 350, maxDelayMs = 2_000)
        assertFalse(coalescer.hasPending)
        assertFalse(coalescer.consumeIfDue(10_000))
        // Typing burst: each keystroke pushes the due time out.
        assertEquals(350L, coalescer.onChange(0))
        assertEquals(350L, coalescer.onChange(100))
        assertEquals(350L, coalescer.onChange(200))
        assertTrue(coalescer.hasPending)
        assertFalse(coalescer.consumeIfDue(549))
        assertTrue(coalescer.consumeIfDue(550))
        // One-shot: a stale timer cannot save twice.
        assertFalse(coalescer.hasPending)
        assertFalse(coalescer.consumeIfDue(10_000))
    }

    @Test fun coalescerMaxDelayBoundsContinuousTyping() {
        val coalescer = SnapshotSaveCoalescer(debounceMs = 350, maxDelayMs = 2_000)
        var now = 0L
        // Keystrokes every 300ms would debounce forever without the cap.
        while (now < 1_800) {
            coalescer.onChange(now)
            now += 300
        }
        // Due at first-change + maxDelay, not last-change + debounce.
        assertEquals(200L, coalescer.onChange(1_800))
        assertFalse(coalescer.consumeIfDue(1_999))
        assertTrue(coalescer.consumeIfDue(2_000))
    }

    @Test fun coalescerClearDropsPendingSave() {
        val coalescer = SnapshotSaveCoalescer()
        coalescer.onChange(0)
        coalescer.clear()
        assertFalse(coalescer.hasPending)
        assertFalse(coalescer.consumeIfDue(Long.MAX_VALUE / 2))
        // The next burst starts a fresh max-delay window.
        assertEquals(350L, coalescer.onChange(5_000))
        assertTrue(coalescer.consumeIfDue(5_350))
    }

    // -- StudySnapshotEncoder --------------------------------------------

    private fun snapshotWithAnswers(questions: List<Question>): StudyUiSnapshot {
        val answered = minOf(50, questions.size)
        val answers = questions.take(answered).mapIndexed { index, q ->
            CommittedAnswer(
                eventId = "s:$index:${q.id.value}",
                questionId = q.id,
                type = QuestionType.MULTIPLE_CHOICE,
                difficulty = Difficulty.MEDIUM,
                correct = index % 2 == 0,
                skipped = false,
                xpEarned = 10,
                timeMs = 1_000L,
            )
        }
        return StudyUiSnapshot(
            sessionId = "s",
            session = SessionState(
                mode = SessionMode.STUDY,
                questions = questions,
                index = answered,
                phase = SessionPhase.PRESENTING,
                answers = answers,
                seed = 7,
                srsCards = questions.associate {
                    it.id to SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1L)
                },
                startedAtMs = 1_000L,
            ),
            draft = StudyDraft(text = ""),
            questionStartedAtMs = 2_000L,
            unpersistedEventIds = listOf("s:${answered - 1}:${questions[answered - 1].id.value}"),
        )
    }

    @Test fun encoderReusesPrefixAcrossDraftOnlyEdits() {
        val questions = (1..200).map { question("q$it") }
        val encoder = StudySnapshotEncoder(questions)
        var snapshot = snapshotWithAnswers(questions)
        assertEquals(encodeStudySnapshot(snapshot), encoder.encode(snapshot))
        assertEquals(1, encoder.prefixEncodes)
        // 100 keystrokes: prefix (answers/cards/flags/hash) encoded once,
        // output byte-identical to the plain full encode every time.
        repeat(100) { i ->
            snapshot = snapshot.copy(draft = snapshot.draft.copy(text = "x".repeat(i + 1)))
            assertEquals(encodeStudySnapshot(snapshot), encoder.encode(snapshot))
        }
        assertEquals(1, encoder.prefixEncodes)
        // The flushed draft + committed answers + unpersisted ids all
        // survive a process-death round trip.
        val decoded = decodeStudySnapshot(
            encoder.encode(snapshot), SessionMode.STUDY, questions, seed = 7, nowMs = 9L,
        )
        assertEquals("x".repeat(100), decoded?.draft?.text)
        assertEquals(50, decoded?.session?.answers?.size)
        assertEquals(snapshot.unpersistedEventIds, decoded?.unpersistedEventIds)
    }

    @Test fun encoderReencodesPrefixWhenSessionOrFlagsChange() {
        val questions = (1..20).map { question("q$it") }
        val encoder = StudySnapshotEncoder(questions)
        val base = snapshotWithAnswers(questions)
        encoder.encode(base)
        assertEquals(1, encoder.prefixEncodes)
        // Streak (persist ack), flags, and session changes each miss.
        val streaked = base.copy(streak = 3)
        assertEquals(encodeStudySnapshot(streaked), encoder.encode(streaked))
        assertEquals(2, encoder.prefixEncodes)
        val flagged = streaked.copy(bookmarkedIds = setOf(questions[0].id))
        assertEquals(encodeStudySnapshot(flagged), encoder.encode(flagged))
        assertEquals(3, encoder.prefixEncodes)
        val advanced = flagged.copy(
            session = flagged.session.copy(index = 51),
            draft = StudyDraft(),
            questionStartedAtMs = 3_000L,
        )
        assertEquals(encodeStudySnapshot(advanced), encoder.encode(advanced))
        assertEquals(4, encoder.prefixEncodes)
        // Draft-only edit on the new prefix hits again.
        val typed = advanced.copy(draft = StudyDraft(text = "hi"))
        assertEquals(encodeStudySnapshot(typed), encoder.encode(typed))
        assertEquals(4, encoder.prefixEncodes)
    }

    @Test fun encoderFallsBackForDifferentQuestionListInstance() {
        val questions = (1..20).map { question("q$it") }
        val encoder = StudySnapshotEncoder(questions)
        val base = snapshotWithAnswers(questions)
        encoder.encode(base)
        // Same ids, different list instance: never reuse a prefix whose
        // question reference was hashed from another list.
        val otherList = questions.toList()
        val moved = base.copy(session = base.session.copy(questions = otherList))
        assertEquals(encodeStudySnapshot(moved), encoder.encode(moved))
        val decoded = decodeStudySnapshot(
            encoder.encode(moved), SessionMode.STUDY, otherList, seed = 7, nowMs = 0L,
        )
        assertEquals(20, decoded?.session?.answers?.size)
    }

    @Test fun precomputedHashEncodeMatchesDefaultEncode() {
        val questions = (1..20).map { question("q$it") }
        val snapshot = snapshotWithAnswers(questions)
        assertEquals(
            encodeStudySnapshot(snapshot),
            encodeStudySnapshot(snapshot, questionListHash(questions)),
        )
    }

    // -- ViewModel wiring --------------------------------------------------

    /**
     * Repository stub via proxy: commitAnswer either suspends forever
     * (persist never acks) or returns immediately, per [ackCommits].
     * Everything else returns Unit/Progress defaults.
     */
    private fun repository(ackCommits: Boolean): KnowlyRepository =
        Proxy.newProxyInstance(
            KnowlyRepository::class.java.classLoader,
            arrayOf(KnowlyRepository::class.java),
        ) { proxy, method, _ ->
            when {
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "equals" -> false
                method.name == "toString" -> "FakeRepository"
                method.name == "commitAnswer" && !ackCommits -> COROUTINE_SUSPENDED
                method.name == "commitAnswer" -> Progress(streak = 1)
                method.returnType == Void.TYPE -> null
                else -> Unit
            }
        } as KnowlyRepository

    private fun viewModel(
        handle: SavedStateHandle,
        questions: List<Question>,
        mode: SessionMode = SessionMode.STUDY,
        ackCommits: Boolean = false,
    ) = StudySessionViewModel(
        savedStateHandle = handle,
        repository = repository(ackCommits),
        profile = AppProfile.LOCAL,
        deckId = "deck-1",
        questionDeckIds = emptyMap(),
        mode = mode,
        questions = questions,
        initialSrs = emptyMap(),
        seed = 42,
        mainDispatcher = Dispatchers.Unconfined,
    )

    private fun savedChunks(handle: SavedStateHandle): ArrayList<String>? =
        handle.get<ArrayList<String>>("studySnapshotChunks")

    private fun decodeSaved(
        handle: SavedStateHandle,
        questions: List<Question>,
        mode: SessionMode = SessionMode.STUDY,
    ): StudyUiSnapshot? = decodeStudySnapshot(
        encoded = joinSaveableChunks(savedChunks(handle)),
        mode = mode,
        questions = questions,
        seed = 42,
        nowMs = 0L,
    )

    @Test fun draftBurstIsCoalescedUntilFlush() {
        val questions = (1..10).map { question("q$it") }
        val handle = SavedStateHandle(emptyMap())
        val vm = viewModel(handle, questions)
        // A burst of keystrokes writes nothing synchronously.
        for (text in listOf("h", "he", "hel", "hell", "hello")) {
            vm.onDraftChange(vm.snapshot.draft.copy(text = text))
            assertNull("draft save must be coalesced, not per-keystroke", savedChunks(handle))
        }
        // Flush (ON_PAUSE in the screen) writes the latest draft once.
        vm.flushPendingSnapshotSave()
        assertEquals("hello", decodeSaved(handle, questions)?.draft?.text)
        // A second flush with nothing pending does not rewrite.
        val written = savedChunks(handle)
        vm.flushPendingSnapshotSave()
        assertSame(written, savedChunks(handle))
        // A no-op draft change neither schedules nor rewrites.
        vm.onDraftChange(vm.snapshot.draft)
        vm.flushPendingSnapshotSave()
        assertSame(written, savedChunks(handle))
    }

    @Test fun committedAnswerIsSavedSynchronouslyBeforePersistAck() {
        val questions = (1..10).map { question("q$it") }
        val handle = SavedStateHandle(emptyMap())
        // commitAnswer suspends forever: the persist never acks, so the
        // only thing that can save this answer from process death is
        // the synchronous snapshot write in commit().
        val vm = viewModel(handle, questions, ackCommits = false)
        vm.onDraftChange(vm.snapshot.draft.copy(selected = "A"))
        assertNull(savedChunks(handle))
        vm.submit(AnswerSubmission.Selection(listOf("A")))
        val decoded = decodeSaved(handle, questions)
        assertEquals(1, decoded?.session?.answers?.size)
        assertEquals(
            listOf(decoded?.session?.answers?.single()?.eventId),
            decoded?.unpersistedEventIds,
        )
        // The pending draft save was superseded, not left to overwrite
        // the committed snapshot with a stale draft later.
        val written = savedChunks(handle)
        vm.flushPendingSnapshotSave()
        assertSame(written, savedChunks(handle))
    }

    @Test fun reviewPendingSubmissionIsSavedSynchronously() {
        val questions = (1..10).map { question("q$it") }
        val handle = SavedStateHandle(emptyMap())
        val vm = viewModel(handle, questions, mode = SessionMode.REVIEW)
        vm.onDraftChange(vm.snapshot.draft.copy(selected = "A"))
        assertNull(savedChunks(handle))
        // Review answers wait for self-grade, but the pending submission
        // itself is an answer: it must survive process death, so it is
        // written immediately, not coalesced with the draft.
        vm.submit(AnswerSubmission.Selection(listOf("A")))
        val decoded = decodeSaved(handle, questions, SessionMode.REVIEW)
        assertEquals(
            AnswerSubmission.Selection(listOf("A")),
            decoded?.draft?.pending,
        )
    }

    @Test fun clearFinishedSessionCancelsPendingDraftSave() {
        val questions = (1..10).map { question("q$it") }
        val handle = SavedStateHandle(emptyMap())
        val vm = viewModel(handle, questions)
        vm.onDraftChange(vm.snapshot.draft.copy(text = "draft"))
        vm.flushPendingSnapshotSave()
        assertTrue(savedChunks(handle) != null)
        vm.onDraftChange(vm.snapshot.draft.copy(text = "more"))
        vm.clearFinishedSession()
        assertNull(savedChunks(handle))
        // The coalesced save must not resurrect the cleared session.
        vm.flushPendingSnapshotSave()
        assertNull(savedChunks(handle))
    }
}
