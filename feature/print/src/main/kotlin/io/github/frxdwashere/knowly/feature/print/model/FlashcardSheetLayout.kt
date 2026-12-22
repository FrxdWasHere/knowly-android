package io.github.frxdwashere.knowly.feature.print.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Flashcard sheet geometry — Android port of web
 * `lib/flashcard-sheet-layout.ts` (#116): a typed cards-per-page
 * count divides the sheet into an N-up grid (fronts sheet, then its
 * mirrored backs sheet for duplex), clamped to what the sheet can
 * hold, and at [EXPLANATION_OMIT_MIN_CARDS_PER_PAGE]+ the backs
 * print the answer only.
 */
object FlashcardSheetLayout {

    /** Hard ceiling for a typed cards-per-page count (web #116). */
    const val MAX_CARDS_PER_PAGE: Int = 24

    /**
     * At this many cards per page and above, card backs print the
     * answer only — the explanation is omitted in every print path,
     * because at 6-up and denser it crowds out the answer.
     */
    const val EXPLANATION_OMIT_MIN_CARDS_PER_PAGE: Int = 6

    /** Default typed count when nothing valid was ever chosen. */
    const val DEFAULT_CARDS_PER_PAGE: Int = 4

    fun flashcardBackOmitsExplanation(cardsPerPage: Int): Boolean =
        cardsPerPage >= EXPLANATION_OMIT_MIN_CARDS_PER_PAGE

    /** Clamp a typed/saved count into 1..max (max itself capped). */
    fun clampCardsPerPage(
        count: Int?,
        max: Int = MAX_CARDS_PER_PAGE,
    ): Int {
        val ceiling = min(MAX_CARDS_PER_PAGE, max(1, max))
        val target = count ?: DEFAULT_CARDS_PER_PAGE
        return min(ceiling, max(1, target))
    }

    /**
     * Most cards a sheet may divide into: one card needs at least
     * ~52x50mm of sheet to stay studyable, so the ceiling follows
     * sheet area (A5 = 11, A4/Letter = 23, A3/Legal hit the 24
     * cap). Corrupt dimensions fall back to A4, as on web.
     */
    fun derivedMaxCardsPerPage(sheetWmm: Double, sheetHmm: Double): Int {
        val area = if (sheetWmm.isFinite() && sheetHmm.isFinite() &&
            sheetWmm > 0.0 && sheetHmm > 0.0
        ) {
            sheetWmm * sheetHmm
        } else {
            PaperSizeId.A4.widthMm * PaperSizeId.A4.heightMm
        }
        return min(
            MAX_CARDS_PER_PAGE,
            max(2, floor(area / 2600.0).toInt()),
        )
    }

    /**
     * Ceiling for the typable count on one sheet. Sheets too small
     * to divide (below A5: A6/A7, small custom sheets) hold one
     * card; eligible sheets use the area ceiling above. Web gates
     * multi-card sheets the same way (`multiCardAllowedCounts` is
     * empty below A5, so its custom limit is 1).
     */
    fun ceilingForSheet(sheetWmm: Double, sheetHmm: Double): Int {
        val shortSide = min(sheetWmm, sheetHmm)
        val longSide = max(sheetWmm, sheetHmm)
        if (!shortSide.isFinite() || !longSide.isFinite() ||
            shortSide < 140.0 || longSide < 200.0
        ) {
            return 1
        }
        return derivedMaxCardsPerPage(sheetWmm, sheetHmm)
    }

    data class Grid(val cols: Int, val rows: Int)

    /**
     * The grid a count imposes on a sheet of the given shape (web
     * `multiCardGrid`): every grid that holds the count is scored —
     * card aspect close to the sheet's own aspect wins (cards keep
     * the sheet's proportions instead of turning into strips), each
     * wasted empty cell costs a fixed penalty so a prime count like
     * 5 packs 2x3 on portrait rather than a 1x5 strip, and ties go
     * to the grid whose larger share sits along the sheet's long
     * edge. A grid whose cards drop below a studyable side (~35mm)
     * is only chosen when no grid keeps both sides at/above it.
     */
    fun multiCardGrid(count: Int, sheetWmm: Double, sheetHmm: Double): Grid {
        val safeCount = clampCardsPerPage(count)
        val sheetW = if (sheetWmm.isFinite() && sheetWmm > 0.0) {
            sheetWmm
        } else {
            PaperSizeId.A4.widthMm
        }
        val sheetH = if (sheetHmm.isFinite() && sheetHmm > 0.0) {
            sheetHmm
        } else {
            PaperSizeId.A4.heightMm
        }
        val sheetAspect = sheetW / sheetH
        data class Candidate(val cols: Int, val rows: Int, val minSide: Double)
        val candidates = (1..safeCount).map { cols ->
            val rows = ceil(safeCount.toDouble() / cols).toInt()
            Candidate(cols, rows, min(sheetW / cols, sheetH / rows))
        }
        val feasible = candidates.filter { it.minSide >= 35.0 }
        val pool = feasible.ifEmpty { candidates }
        var best: Candidate? = null
        var bestScore = Double.POSITIVE_INFINITY
        for (candidate in pool) {
            val waste = candidate.cols * candidate.rows - safeCount
            val cardAspect = (sheetW / candidate.cols) /
                (sheetH / candidate.rows)
            val score = abs(ln(cardAspect / sheetAspect)) + waste * 0.75
            // Ties go to the grid whose larger share sits along the
            // sheet's long edge (portrait: more rows; landscape:
            // more cols) — that keeps 2-up halving along the long
            // edge, where both grids score identically.
            val longEdgeShare = if (sheetH >= sheetW) {
                candidate.rows - candidate.cols
            } else {
                candidate.cols - candidate.rows
            }
            val current = best
            val bestShare = if (current == null) {
                Int.MIN_VALUE
            } else if (sheetH >= sheetW) {
                current.rows - current.cols
            } else {
                current.cols - current.rows
            }
            if (current == null || score < bestScore - 1e-9 ||
                (abs(score - bestScore) <= 1e-9 && longEdgeShare > bestShare)
            ) {
                best = candidate
                bestScore = score
            }
        }
        val chosen = best ?: return Grid(1, 1)
        return Grid(chosen.cols, chosen.rows)
    }

    /**
     * Cell index a card's back occupies on the mirrored backs sheet
     * for long-edge duplex: portrait sheets flip around the long
     * (vertical) edge, so columns mirror; landscape sheets flip
     * around their long (horizontal) edge, so rows mirror.
     */
    fun mirroredCellIndex(
        index: Int,
        grid: Grid,
        landscape: Boolean,
    ): Int {
        val col = index % grid.cols
        val row = index / grid.cols
        val mirroredCol = if (landscape) col else grid.cols - 1 - col
        val mirroredRow = if (landscape) grid.rows - 1 - row else row
        return mirroredRow * grid.cols + mirroredCol
    }
}
