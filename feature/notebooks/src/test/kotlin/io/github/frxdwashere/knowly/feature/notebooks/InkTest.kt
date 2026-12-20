package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.model.EraserMode
import io.github.frxdwashere.knowly.feature.notebooks.model.InkEraser
import io.github.frxdwashere.knowly.feature.notebooks.model.InkGeometry
import io.github.frxdwashere.knowly.feature.notebooks.model.InkPoint
import io.github.frxdwashere.knowly.feature.notebooks.model.InkTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteBounds
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteHistory
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteHitTest
import io.github.frxdwashere.knowly.feature.notebooks.model.StrokeBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkTest {

    private fun stroke(
        id: String = "s1",
        points: List<InkPoint>,
        width: Double = 3.0,
    ) = NoteElement.Stroke(id = id, points = points, width = width)

    @Test
    fun simplifyKeepsEndpointsAndDropsCollinearPoints() {
        val points = (0..10).map { InkPoint(it * 10.0, 0.0, 0.5) }
        val simplified = InkGeometry.simplify(points, epsilon = 0.6)
        assertEquals(2, simplified.size)
        assertEquals(points.first(), simplified.first())
        assertEquals(points.last(), simplified.last())
    }

    @Test
    fun simplifyKeepsCorners() {
        val points = listOf(
            InkPoint(0.0, 0.0), InkPoint(50.0, 0.0),
            InkPoint(50.0, 50.0), InkPoint(100.0, 50.0),
        )
        val simplified = InkGeometry.simplify(points, epsilon = 0.6)
        assertEquals(4, simplified.size)
    }

    @Test
    fun chaikinPreservesEndpointsAndInterpolatesPressure() {
        val points = listOf(InkPoint(0.0, 0.0, 0.0), InkPoint(100.0, 0.0, 1.0), InkPoint(100.0, 100.0, 1.0))
        val smoothed = InkGeometry.chaikin(points, iterations = 1)
        assertEquals(points.first(), smoothed.first())
        assertEquals(points.last(), smoothed.last())
        assertTrue(smoothed.size > points.size)
        assertTrue(smoothed.all { it.pressure in 0.0..1.0 })
    }

    @Test
    fun pressureControlsPenWidthButNotHighlighter() {
        val light = InkGeometry.widthAt(InkTool.PEN, 4.0, pressure = 0.0)
        val heavy = InkGeometry.widthAt(InkTool.PEN, 4.0, pressure = 1.0)
        assertTrue(heavy > light * 2)
        assertEquals(
            InkGeometry.widthAt(InkTool.HIGHLIGHTER, 4.0, 0.0),
            InkGeometry.widthAt(InkTool.HIGHLIGHTER, 4.0, 1.0),
            0.001,
        )
        assertTrue(InkGeometry.opacityFor(InkTool.HIGHLIGHTER, 1.0) <= 0.45)
    }

    @Test
    fun strokeBuilderFiltersNoiseAndSimplifies() {
        val builder = StrokeBuilder(InkTool.PEN, "#1f2937", 3.0)
        builder.add(0.0, 0.0, 0.2)
        builder.add(0.1, 0.1, 0.3)
        builder.add(50.0, 0.0, 0.8)
        builder.add(100.0, 0.0, 0.9)
        val built = builder.build("s1")
        assertNotNull(built)
        assertTrue(built!!.points.size <= 3)
        assertEquals(0.9, built.points.last().pressure, 0.001)
    }

    @Test
    fun quadraticSegmentsCoverStroke() {
        val points = listOf(
            InkPoint(0.0, 0.0), InkPoint(10.0, 10.0),
            InkPoint(20.0, 0.0), InkPoint(30.0, 10.0),
        )
        val segments = InkGeometry.quadraticSegments(points)
        assertEquals(3, segments.size)
        assertEquals(points.first(), segments.first().first)
        assertEquals(points.last(), segments.last().third)
        assertTrue(InkGeometry.quadraticSegments(listOf(InkPoint(1.0, 1.0))).isEmpty())
    }

    @Test
    fun hitTestFindsStrokeAndBoxedElementsTopmostFirst() {
        val ink = stroke(points = listOf(InkPoint(0.0, 0.0), InkPoint(100.0, 0.0)))
        val sticky = NoteElement.Sticky(
            id = "st1", x = 40.0, y = -20.0, width = 80.0, height = 80.0, text = "hi",
        )
        assertEquals(sticky, NoteHitTest.topmostAt(listOf(ink, sticky), 50.0, 0.0))
        assertEquals(ink, NoteHitTest.topmostAt(listOf(ink, sticky), 10.0, 2.0))
        assertNull(NoteHitTest.topmostAt(listOf(ink, sticky), 500.0, 500.0))
    }

    @Test
    fun strokeEraserRemovesWholeStrokeOnly() {
        val ink = stroke(points = listOf(InkPoint(0.0, 0.0), InkPoint(100.0, 0.0)))
        val text = NoteElement.TextBox(
            id = "t1", x = 40.0, y = -10.0, width = 40.0, height = 30.0, text = "keep",
        )
        val result = InkEraser.eraseAt(
            listOf(ink, text), x = 50.0, y = 0.0, radius = 10.0, mode = EraserMode.STROKE,
        )
        assertEquals(listOf(text), result)
    }

    @Test
    fun pointEraserSplitsStrokeAndLeavesNoInkInsideDisc() {
        val ink = stroke(
            points = (0..20).map { InkPoint(it * 10.0, 0.0, 0.5) },
            width = 2.0,
        )
        val result = InkEraser.eraseAt(
            listOf(ink), x = 100.0, y = 0.0, radius = 15.0, mode = EraserMode.POINT,
            idFactory = { "split" },
        ).filterIsInstance<NoteElement.Stroke>()
        assertEquals(2, result.size)
        assertEquals("s1", result[0].id)
        assertEquals("split", result[1].id)
        for (piece in result) {
            for (point in piece.points) {
                val distance = kotlin.math.hypot(point.x - 100.0, point.y)
                assertTrue("point inside eraser disc: $point", distance >= 15.0)
            }
        }
        // Both surviving ends are present.
        assertEquals(0.0, result[0].points.first().x, 0.001)
        assertEquals(200.0, result[1].points.last().x, 0.001)
    }

    @Test
    fun pointEraserMissesDistantStroke() {
        val ink = stroke(points = listOf(InkPoint(0.0, 0.0), InkPoint(100.0, 0.0)))
        val result = InkEraser.eraseAt(
            listOf(ink), x = 50.0, y = 200.0, radius = 10.0, mode = EraserMode.POINT,
        )
        assertEquals(listOf(ink), result)
    }

    @Test
    fun boxedElementMoveResizeAndBounds() {
        val box = NoteElement.TextBox(
            id = "t1", x = 10.0, y = 20.0, width = 100.0, height = 50.0, text = "x",
        )
        assertEquals(NoteBounds(10.0, 20.0, 100.0, 50.0), box.bounds())
        val moved = box.movedBy(5.0, -5.0) as NoteElement.TextBox
        assertEquals(15.0, moved.x, 0.001)
        assertEquals(15.0, moved.y, 0.001)
        val resized = box.resizedTo(NoteBounds(0.0, 0.0, 200.0, 100.0)) as NoteElement.TextBox
        assertEquals(200.0, resized.width, 0.001)
    }

    @Test
    fun strokeResizeScalesPoints() {
        val ink = stroke(points = listOf(InkPoint(0.0, 0.0), InkPoint(100.0, 50.0)))
        val resized = ink.resizedTo(NoteBounds(10.0, 10.0, 200.0, 100.0))
            as NoteElement.Stroke
        assertEquals(10.0, resized.bounds().x, 1.0)
        assertTrue(resized.bounds().width > ink.bounds().width)
    }

    @Test
    fun historyUndoRedoAndBranchClearing() {
        val history = NoteHistory<List<String>>(capacity = 3)
        assertFalse(history.canUndo)
        history.push(listOf("a"))
        history.push(listOf("a", "b"))
        assertEquals(listOf("a", "b"), history.undo(listOf("a", "b", "c")))
        assertTrue(history.canRedo)
        assertEquals(listOf("a", "b", "c"), history.redo(listOf("a", "b")))
        history.undo(listOf("a", "b", "c"))
        history.push(listOf("a", "b")) // new edit clears redo
        assertFalse(history.canRedo)
    }

    @Test
    fun historyCapacityIsBounded() {
        val history = NoteHistory<Int>(capacity = 2)
        history.push(1); history.push(2); history.push(3)
        assertEquals(2, history.undoDepth)
        assertEquals(3, history.undo(4))
        assertEquals(2, history.undo(3))
        assertNull(history.undo(2))
    }
}
