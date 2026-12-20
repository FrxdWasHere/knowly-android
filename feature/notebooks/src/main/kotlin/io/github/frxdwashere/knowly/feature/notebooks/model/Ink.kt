package io.github.frxdwashere.knowly.feature.notebooks.model

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ink geometry: smoothing, simplification, pressure widths, hit-testing and
 * erasing. Pure math, no Android types, so every rule is JVM-tested.
 *
 * Stored strokes keep the sampled points (simplified on pen-up); rendering
 * draws midpoint-quadratic curves through them, which is what makes fast
 * handwriting look like ink instead of a polyline.
 */

object InkGeometry {
    /** Points closer than this (page units) are sampling noise. */
    const val MIN_POINT_DISTANCE: Double = 0.75

    /** Ramer–Douglas–Peucker tolerance applied on pen-up. */
    const val SIMPLIFY_EPSILON: Double = 0.6

    fun distance(a: InkPoint, b: InkPoint): Double = hypot(a.x - b.x, a.y - b.y)

    /** Drop points that barely moved; always keeps first and last. */
    fun filterClose(points: List<InkPoint>, minDistance: Double = MIN_POINT_DISTANCE): List<InkPoint> {
        if (points.size <= 2) return points
        val out = mutableListOf(points.first())
        for (i in 1 until points.lastIndex) {
            if (distance(out.last(), points[i]) >= minDistance) out += points[i]
        }
        out += points.last()
        return out
    }

    /**
     * Chaikin corner-cutting: each pass replaces every segment with two
     * points at ¼ and ¾. Pressure is interpolated the same way, so a
     * pressure ramp stays a ramp. Endpoints are preserved.
     */
    fun chaikin(points: List<InkPoint>, iterations: Int = 1): List<InkPoint> {
        var current = points
        repeat(iterations.coerceIn(0, 4)) {
            if (current.size < 3) return current
            val out = mutableListOf(current.first())
            for (i in 0 until current.lastIndex) {
                val a = current[i]
                val b = current[i + 1]
                out += InkPoint(
                    x = a.x * 0.75 + b.x * 0.25,
                    y = a.y * 0.75 + b.y * 0.25,
                    pressure = a.pressure * 0.75 + b.pressure * 0.25,
                )
                out += InkPoint(
                    x = a.x * 0.25 + b.x * 0.75,
                    y = a.y * 0.25 + b.y * 0.75,
                    pressure = a.pressure * 0.25 + b.pressure * 0.75,
                )
            }
            out += current.last()
            current = out
        }
        return current
    }

    /** Ramer–Douglas–Peucker simplification; endpoints always survive. */
    fun simplify(points: List<InkPoint>, epsilon: Double = SIMPLIFY_EPSILON): List<InkPoint> {
        if (points.size <= 2 || epsilon <= 0.0) return points
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        simplifyRange(points, 0, points.lastIndex, epsilon, keep)
        return points.filterIndexed { index, _ -> keep[index] }
    }

    private fun simplifyRange(
        points: List<InkPoint>,
        start: Int,
        end: Int,
        epsilon: Double,
        keep: BooleanArray,
    ) {
        if (end <= start + 1) return
        var maxDistance = 0.0
        var maxIndex = -1
        for (i in start + 1 until end) {
            val d = perpendicularDistance(points[i], points[start], points[end])
            if (d > maxDistance) {
                maxDistance = d
                maxIndex = i
            }
        }
        if (maxIndex >= 0 && maxDistance > epsilon) {
            keep[maxIndex] = true
            simplifyRange(points, start, maxIndex, epsilon, keep)
            simplifyRange(points, maxIndex, end, epsilon, keep)
        }
    }

    fun perpendicularDistance(p: InkPoint, a: InkPoint, b: InkPoint): Double {
        val length = distance(a, b)
        if (length == 0.0) return distance(p, a)
        val area = kotlin.math.abs(
            (b.x - a.x) * (a.y - p.y) - (a.x - p.x) * (b.y - a.y),
        )
        return area / length
    }

    /** Shortest distance from [p] to segment [a]–[b]. */
    fun distanceToSegment(p: InkPoint, a: InkPoint, b: InkPoint): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSq = dx * dx + dy * dy
        if (lengthSq == 0.0) return distance(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSq).coerceIn(0.0, 1.0)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    /** Shortest distance from a point to a whole stroke (single dot = to the dot). */
    fun distanceToStroke(x: Double, y: Double, points: List<InkPoint>): Double {
        if (points.isEmpty()) return Double.POSITIVE_INFINITY
        val p = InkPoint(x, y)
        if (points.size == 1) return distance(p, points[0])
        var best = Double.POSITIVE_INFINITY
        for (i in 0 until points.lastIndex) {
            best = min(best, distanceToSegment(p, points[i], points[i + 1]))
        }
        return best
    }

    /**
     * Rendered width for one point. Pen/pencil follow stylus pressure
     * (0.35×–1.35× of nominal); a finger reports pressure 0.5 on most
     * devices, which lands near nominal. Highlighters stay flat and wide.
     */
    fun widthAt(tool: InkTool, nominalWidth: Double, pressure: Double): Double {
        val base = nominalWidth.coerceIn(0.5, 64.0)
        return when (tool) {
            InkTool.HIGHLIGHTER -> base * 4.0
            InkTool.PENCIL -> base * (0.45 + 0.8 * pressure.coerceIn(0.0, 1.0))
            InkTool.PEN -> base * (0.35 + 1.0 * pressure.coerceIn(0.0, 1.0))
        }
    }

    fun opacityFor(tool: InkTool, storedOpacity: Double): Double = when (tool) {
        InkTool.HIGHLIGHTER -> min(storedOpacity, 0.45)
        InkTool.PENCIL -> min(storedOpacity, 0.85)
        InkTool.PEN -> storedOpacity
    }.coerceIn(0.05, 1.0)

    /**
     * Midpoint-quadratic render segments: quadratic Bézier control points
     * (the sampled points) with segment ends at segment midpoints. Returns
     * (start, control, end) triples the canvas turns into a Path. A single
     * point renders as a dot (empty list; caller draws a circle).
     */
    fun quadraticSegments(points: List<InkPoint>): List<Triple<InkPoint, InkPoint, InkPoint>> {
        if (points.size < 2) return emptyList()
        if (points.size == 2) {
            val mid = midpoint(points[0], points[1])
            return listOf(Triple(points[0], mid, points[1]))
        }
        val out = mutableListOf<Triple<InkPoint, InkPoint, InkPoint>>()
        var start = points[0]
        for (i in 1 until points.lastIndex) {
            val end = midpoint(points[i], points[i + 1])
            out += Triple(start, points[i], end)
            start = end
        }
        out += Triple(start, points.last(), points.last())
        return out
    }

    fun midpoint(a: InkPoint, b: InkPoint): InkPoint = InkPoint(
        x = (a.x + b.x) / 2,
        y = (a.y + b.y) / 2,
        pressure = (a.pressure + b.pressure) / 2,
    )

    /** Total polyline length in page units. */
    fun strokeLength(points: List<InkPoint>): Double {
        var total = 0.0
        for (i in 0 until points.lastIndex) total += distance(points[i], points[i + 1])
        return total
    }
}

/** Hit-testing shared by select / move / eraser. */
object NoteHitTest {
    /** Topmost element under the point, or null. Later elements are on top. */
    fun topmostAt(elements: List<NoteElement>, x: Double, y: Double, tolerance: Double = 10.0): NoteElement? =
        elements.asReversed().firstOrNull { hit(it, x, y, tolerance) }

    fun hit(element: NoteElement, x: Double, y: Double, tolerance: Double = 10.0): Boolean =
        when (element) {
            is NoteElement.Stroke -> {
                val reach = max(tolerance, element.width)
                element.bounds().inflated(reach).contains(x, y) &&
                    InkGeometry.distanceToStroke(x, y, element.points) <= reach
            }
            else -> element.bounds().contains(x, y, tolerance)
        }

    /** Elements intersecting a marquee rectangle (select-by-drag). */
    fun inRect(elements: List<NoteElement>, rect: NoteBounds): List<NoteElement> =
        elements.filter { it.bounds().intersects(rect) }
}

enum class EraserMode { STROKE, POINT }

/**
 * Erasing. [EraserMode.STROKE] removes whole strokes touched by the eraser
 * (boxed elements are never erased — delete them via selection, matching
 * web). [EraserMode.POINT] cuts strokes at the eraser disc, splitting one
 * stroke into the surviving runs on either side.
 */
object InkEraser {
    fun eraseAt(
        elements: List<NoteElement>,
        x: Double,
        y: Double,
        radius: Double,
        mode: EraserMode,
        idFactory: () -> String = { newNotebookId("el") },
    ): List<NoteElement> = when (mode) {
        EraserMode.STROKE -> elements.filterNot { element ->
            element is NoteElement.Stroke &&
                InkGeometry.distanceToStroke(x, y, element.points) <= radius + element.width / 2
        }
        EraserMode.POINT -> elements.flatMap { element ->
            if (element !is NoteElement.Stroke) {
                listOf(element)
            } else {
                cutStroke(element, x, y, radius, idFactory)
            }
        }
    }

    /**
     * Split [stroke] around the eraser disc. Segments crossing the disc are
     * clipped at the disc boundary so no ink survives inside it; runs of a
     * single surviving point are kept as dots.
     */
    fun cutStroke(
        stroke: NoteElement.Stroke,
        x: Double,
        y: Double,
        radius: Double,
        idFactory: () -> String = { newNotebookId("el") },
    ): List<NoteElement.Stroke> {
        if (stroke.points.isEmpty()) return listOf(stroke)
        val reach = radius + stroke.width / 2
        if (InkGeometry.distanceToStroke(x, y, stroke.points) > reach) return listOf(stroke)

        val runs = mutableListOf<MutableList<InkPoint>>()
        var current = mutableListOf<InkPoint>()
        fun flush() {
            if (current.isNotEmpty()) {
                runs += current
                current = mutableListOf()
            }
        }
        fun inside(p: InkPoint): Boolean = hypot(p.x - x, p.y - y) <= reach

        val points = stroke.points
        if (points.size == 1) {
            return if (inside(points[0])) emptyList() else listOf(stroke)
        }
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val aIn = inside(a)
            val bIn = inside(b)
            when {
                !aIn && !bIn -> {
                    // Segment may still clip the disc between its ends.
                    if (InkGeometry.distanceToSegment(InkPoint(x, y), a, b) > reach) {
                        if (current.isEmpty()) current += a
                        current += b
                    } else {
                        val (entry, exit) = discCrossings(a, b, x, y, reach)
                        if (current.isEmpty()) current += a
                        if (entry != null) current += entry
                        flush()
                        if (exit != null) current += exit
                        current += b
                    }
                }
                !aIn && bIn -> {
                    if (current.isEmpty()) current += a
                    discCrossings(a, b, x, y, reach).first?.let { current += it }
                    flush()
                }
                aIn && !bIn -> {
                    discCrossings(a, b, x, y, reach).second?.let { current += it }
                    current += b
                }
                else -> flush() // both inside: nothing survives
            }
        }
        flush()
        return runs.mapIndexed { index, run ->
            if (index == 0) stroke.copy(points = run) else stroke.copy(id = idFactory(), points = run)
        }
    }

    /**
     * Entry/exit points of segment a→b through the disc (cx, cy, r), as
     * interpolated points (pressure interpolated too). Either may be null
     * when the segment only touches on one side.
     */
    fun discCrossings(
        a: InkPoint,
        b: InkPoint,
        cx: Double,
        cy: Double,
        r: Double,
    ): Pair<InkPoint?, InkPoint?> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val fx = a.x - cx
        val fy = a.y - cy
        val qa = dx * dx + dy * dy
        if (qa == 0.0) return null to null
        val qb = 2 * (fx * dx + fy * dy)
        val qc = fx * fx + fy * fy - r * r
        val discriminant = qb * qb - 4 * qa * qc
        if (discriminant < 0) return null to null
        val root = sqrt(discriminant)
        val t1 = (-qb - root) / (2 * qa)
        val t2 = (-qb + root) / (2 * qa)
        fun at(t: Double): InkPoint? =
            if (t in 0.0..1.0) {
                InkPoint(
                    x = a.x + t * dx,
                    y = a.y + t * dy,
                    pressure = a.pressure + t * (b.pressure - a.pressure),
                )
            } else {
                null
            }
        return at(t1) to at(t2)
    }
}

/**
 * Bounded undo/redo over immutable page-element snapshots. Every committed
 * edit pushes the previous state; a new edit clears the redo branch.
 */
class NoteHistory<T>(private val capacity: Int = 100) {
    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size

    /** Record [previous] before applying a new edit. */
    fun push(previous: T) {
        undoStack.addLast(previous)
        while (undoStack.size > capacity) undoStack.removeFirst()
        redoStack.clear()
    }

    /** Returns the state to restore, recording [current] for redo. */
    fun undo(current: T): T? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(current)
        return undoStack.removeLast()
    }

    fun redo(current: T): T? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(current)
        return redoStack.removeLast()
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

/** Live stroke being drawn; finalises into a simplified [NoteElement.Stroke]. */
class StrokeBuilder(
    val tool: InkTool,
    val color: String,
    val width: Double,
    val opacity: Double = 1.0,
) {
    private val raw = mutableListOf<InkPoint>()
    val points: List<InkPoint> get() = raw.toList()
    val isEmpty: Boolean get() = raw.isEmpty()

    fun add(x: Double, y: Double, pressure: Double = 0.5) {
        val point = InkPoint(x, y, pressure).coerced()
        val last = raw.lastOrNull()
        if (last == null || InkGeometry.distance(last, point) >= InkGeometry.MIN_POINT_DISTANCE) {
            raw += point
        } else if (raw.isNotEmpty()) {
            // Keep the freshest pressure/position for the tail point.
            raw[raw.lastIndex] = point
        }
    }

    fun build(id: String = newNotebookId("el")): NoteElement.Stroke? {
        if (raw.isEmpty()) return null
        val cleaned = InkGeometry.simplify(InkGeometry.filterClose(raw))
        return NoteElement.Stroke(
            id = id,
            tool = tool,
            points = cleaned,
            color = color,
            width = width,
            opacity = opacity,
        )
    }
}
