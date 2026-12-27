package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import io.github.frxdwashere.knowly.feature.create.BlockDraft
import io.github.frxdwashere.knowly.feature.create.ExamQuestionDraft
import io.github.frxdwashere.knowly.feature.create.QuestionDraft

/**
 * Stability wrappers for editor question rows (perf).
 *
 * [QuestionDraft] / [ExamQuestionDraft] are data classes holding
 * `List` fields, so the Compose compiler classifies them unstable
 * and every row composable taking one is non-skippable: typing in
 * one question recomposed every visible question row (each row is
 * a card of text fields and chip rows), and the row lambdas made
 * it worse by capturing the whole pool list, so they were new,
 * unstable instances on every keystroke too.
 *
 * These wrappers are [Immutable] with equality delegating to the
 * draft: an untouched row keeps the same draft instance (pool
 * edits copy the list, not its elements), so wrapper equality is
 * the data-class identity fast path, and a row whose draft,
 * index and total are unchanged now skips recomposition entirely.
 * Only the row being edited (new draft instance) recomposes.
 * The drafts themselves stay plain serializable models; the
 * wrapper lives only at the composable boundary.
 */
@Immutable
internal class StableQuestionDraft(val draft: QuestionDraft) {
    override fun equals(other: Any?): Boolean =
        other is StableQuestionDraft && draft == other.draft

    override fun hashCode(): Int = draft.hashCode()
}

/** Exam-grade twin of [StableQuestionDraft]. */
@Immutable
internal class StableExamQuestionDraft(val draft: ExamQuestionDraft) {
    override fun equals(other: Any?): Boolean =
        other is StableExamQuestionDraft && draft == other.draft

    override fun hashCode(): Int = draft.hashCode()
}

/** Block-row twin of [StableQuestionDraft]. */
@Immutable
internal class StableBlockDraft(val draft: BlockDraft) {
    override fun equals(other: Any?): Boolean =
        other is StableBlockDraft && draft == other.draft

    override fun hashCode(): Int = draft.hashCode()
}

/**
 * [Immutable] list for row parameters that are plain lists (exam
 * type wires, section move targets): equality delegates to the
 * list, so a rebuilt-but-equal list still lets the row skip.
 */
@Immutable
internal class StableList<T>(val items: List<T>) {
    override fun equals(other: Any?): Boolean =
        other is StableList<*> && items == other.items

    override fun hashCode(): Int = items.hashCode()
}

/** The five row actions of one pool question, as stable lambdas. */
internal class PoolRowCallbacks<T>(
    val onChange: (T) -> Unit,
    val onMoveUp: () -> Unit,
    val onMoveDown: () -> Unit,
    val onDelete: () -> Unit,
    val onDuplicate: (() -> Unit)?,
)

/**
 * Row callbacks that stay the same instance across keystrokes.
 *
 * The lambdas capture only [index] and two [State] holders, never
 * the pool itself: [itemsState] / [onChangeState] are
 * `rememberUpdatedState` holders the caller refreshes each
 * recomposition, so a remembered lambda always acts on the
 * latest pool through the latest `onChange` instead of the
 * snapshot captured when the row first composed. A new callback
 * set is minted only when the row's [index] changes (insert,
 * delete or reorder above it) — exactly when the row's
 * "Question N" label changes and it must recompose anyway.
 *
 * Semantics match the captured-snapshot lambdas this replaces:
 * change replaces at [index], moves swap with the neighbour
 * ([moved] no-ops out of range), delete drops [index], and
 * [duplicate] transforms the latest pool. The one difference is
 * a tap landing after the pool shrank past [index] without an
 * intervening recomposition: it now no-ops instead of
 * resurrecting the captured snapshot.
 */
@Composable
internal fun <T> rememberPoolRowCallbacks(
    index: Int,
    itemsState: State<List<T>>,
    onChangeState: State<(List<T>) -> Unit>,
    duplicate: ((List<T>, Int) -> List<T>)? = null,
): PoolRowCallbacks<T> {
    val duplicateState = rememberUpdatedState(duplicate)
    return remember(index, duplicate != null) {
        PoolRowCallbacks(
            onChange = { updated ->
                onChangeState.value(
                    itemsState.value.replaced(index, updated),
                )
            },
            onMoveUp = {
                onChangeState.value(
                    itemsState.value.moved(index, index - 1),
                )
            },
            onMoveDown = {
                onChangeState.value(
                    itemsState.value.moved(index, index + 1),
                )
            },
            onDelete = {
                onChangeState.value(
                    itemsState.value.filterIndexed { i, _ -> i != index },
                )
            },
            onDuplicate = if (duplicate == null) {
                null
            } else {
                {
                    duplicateState.value?.let { transform ->
                        onChangeState.value(
                            transform(itemsState.value, index),
                        )
                    }
                }
            },
        )
    }
}
