package io.github.frxdwashere.knowly.feature.notebooks.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign as ComposeTextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.feature.notebooks.model.InkGeometry
import io.github.frxdwashere.knowly.feature.notebooks.model.InkTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteBounds
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePaperMode
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePaperPair
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteTool
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.ShapeKind
import io.github.frxdwashere.knowly.feature.notebooks.model.StrokeBuilder
import io.github.frxdwashere.knowly.feature.notebooks.model.TextAlign
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Parse `#rgb`/`#rrggbb`/`#aarrggbb`; falls back to paper ink. */
fun parseNoteColor(hex: String, fallback: Color = Color(0xFF1F2937)): Color {
    val raw = hex.trim().removePrefix("#")
    val value = raw.toLongOrNull(16) ?: return fallback
    return when (raw.length) {
        3 -> {
            val r = ((value shr 8) and 0xF).toInt()
            val g = ((value shr 4) and 0xF).toInt()
            val b = (value and 0xF).toInt()
            Color(r * 17, g * 17, b * 17)
        }
        6 -> Color(0xFF000000L or value)
        8 -> Color(value)
        else -> fallback
    }
}

data class CanvasCallbacks(
    val onStrokeFinished: (StrokeBuilder) -> Unit,
    val onErase: (x: Double, y: Double, begin: Boolean) -> Unit,
    val onSelectAt: (x: Double, y: Double) -> Unit,
    val onTapAt: (x: Double, y: Double) -> Unit,
    val onDragElement: (elementId: String, dx: Double, dy: Double, begin: Boolean) -> Unit,
    val onResizeElement: (elementId: String, bounds: NoteBounds, begin: Boolean) -> Unit,
    val onBoxCreated: (bounds: NoteBounds) -> Unit,
    val elementAt: (x: Double, y: Double) -> NoteElement?,
    val selectedElement: () -> NoteElement?,
)

/**
 * The notebook page canvas. Page units are scaled to fit, with pinch
 * zoom/pan on the pan tool (and two-finger gestures in any tool that is not
 * actively inking). Stylus input carries pressure into stroke width; while
 * a stylus is down (or was down within [PALM_REJECT_MS]) touch pointers are
 * ignored — palm rejection. A stylus eraser end maps to the eraser.
 */
@Composable
fun NotebookCanvas(
    page: NotePage,
    tool: NoteTool,
    inkTool: InkTool,
    activeColor: String,
    strokeWidth: Double,
    selectedElementId: String?,
    mediaBitmaps: Map<String, ImageBitmap>,
    contentDescription: String,
    callbacks: CanvasCallbacks,
    modifier: Modifier = Modifier,
    fitSignal: Int = 0,
) {
    val palette = LocalKnowlyPalette.current
    val textMeasurer = rememberTextMeasurer()
    var zoom by remember(page.id, fitSignal) { mutableFloatStateOf(1f) }
    var pan by remember(page.id, fitSignal) { mutableStateOf(Offset.Zero) }
    var liveStroke by remember(page.id) { mutableStateOf<StrokeBuilder?>(null) }
    var liveBox by remember(page.id) { mutableStateOf<NoteBounds?>(null) }
    // Bump to redraw while a stroke is being sampled.
    var liveTick by remember(page.id) { mutableStateOf(0) }

    Box(
        modifier = modifier
            .background(palette.surface2)
            .semantics { this.contentDescription = contentDescription },
    ) {
        // Two draw layers, deliberately separate nodes: the static
        // page (template, every element, text measurement, images)
        // below, and the live stroke/box overlay above it. Inking
        // bumps liveTick on every pointer move; when both lived in
        // one Canvas that invalidated the whole page draw, so a
        // dense dotted page re-measured every text box and
        // re-stroked every finished stroke per sampled point —
        // quadratic lag on Potato hardware. Now a move redraws
        // only the in-progress stroke. The base layer still
        // redraws when the page/selection/media actually change
        // (stroke finished, erase, drag) and on zoom/pan, which
        // both layers read in the draw phase.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val (scale, origin) = pageTransform(size, page, zoom, pan)
            drawPage(
                page = page,
                origin = origin,
                scale = scale,
                selectedElementId = selectedElementId,
                mediaBitmaps = mediaBitmaps,
                textMeasurer = textMeasurer,
                selectionColor = palette.primary,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(page.id, tool, inkTool, activeColor, strokeWidth) {
                    val fit = min(
                        size.width / page.width.toFloat(),
                        size.height / page.height.toFloat(),
                    ).coerceAtLeast(0.01f)
                    fun scale(): Float = fit * zoom
                    fun origin(): Offset = Offset(
                        (size.width - page.width.toFloat() * scale()) / 2f + pan.x,
                        (size.height - page.height.toFloat() * scale()) / 2f + pan.y,
                    )
                    fun toPage(position: Offset): Offset {
                        val o = origin()
                        val s = scale()
                        return Offset((position.x - o.x) / s, (position.y - o.y) / s)
                    }

                    var activePointer: PointerId? = null
                    var stylusDown = false
                    var lastStylusAtMs = 0L
                    var dragStartPage: Offset? = null
                    var lastPage: Offset? = null
                    var dragElementId: String? = null
                    var resizing = false
                    var movedDistance = 0f

                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val now = System.currentTimeMillis()
                            // Palm rejection: stylus wins over touch.
                            val stylusChange = event.changes.firstOrNull {
                                it.type == PointerType.Stylus || it.type == PointerType.Eraser
                            }
                            if (stylusChange != null && stylusChange.pressed) {
                                stylusDown = true
                                lastStylusAtMs = now
                            }
                            val palmRejected = stylusDown || now - lastStylusAtMs < PALM_REJECT_MS

                            for (change in event.changes) {
                                val isStylus = change.type == PointerType.Stylus ||
                                    change.type == PointerType.Eraser
                                if (!isStylus && palmRejected && activePointer != change.id) {
                                    continue
                                }
                                val effectiveTool = if (change.type == PointerType.Eraser) {
                                    NoteTool.ERASER
                                } else {
                                    tool
                                }
                                val pagePos = toPage(change.position)

                                when (event.type) {
                                    PointerEventType.Press -> {
                                        if (activePointer != null) continue
                                        activePointer = change.id
                                        dragStartPage = pagePos
                                        lastPage = pagePos
                                        movedDistance = 0f
                                        resizing = false
                                        dragElementId = null
                                        when (effectiveTool) {
                                            NoteTool.PEN, NoteTool.PENCIL, NoteTool.HIGHLIGHTER -> {
                                                val builder = StrokeBuilder(
                                                    tool = inkTool,
                                                    color = activeColor,
                                                    width = strokeWidth,
                                                )
                                                builder.add(
                                                    pagePos.x.toDouble(),
                                                    pagePos.y.toDouble(),
                                                    pressureOf(change.pressure, isStylus),
                                                )
                                                liveStroke = builder
                                                liveTick++
                                            }
                                            NoteTool.ERASER -> callbacks.onErase(
                                                pagePos.x.toDouble(), pagePos.y.toDouble(), true,
                                            )
                                            NoteTool.SELECT, NoteTool.MOVE -> {
                                                val selected = callbacks.selectedElement()
                                                val handle = selected?.bounds()?.let {
                                                    NoteBounds(it.right - 28, it.bottom - 28, 56.0, 56.0)
                                                }
                                                if (selected != null && handle != null &&
                                                    handle.contains(
                                                        pagePos.x.toDouble(),
                                                        pagePos.y.toDouble(),
                                                    )
                                                ) {
                                                    resizing = true
                                                    dragElementId = selected.id
                                                    callbacks.onResizeElement(
                                                        selected.id, selected.bounds(), true,
                                                    )
                                                } else {
                                                    callbacks.onSelectAt(
                                                        pagePos.x.toDouble(),
                                                        pagePos.y.toDouble(),
                                                    )
                                                    dragElementId = callbacks.elementAt(
                                                        pagePos.x.toDouble(),
                                                        pagePos.y.toDouble(),
                                                    )?.id
                                                }
                                            }
                                            NoteTool.TEXT, NoteTool.STICKY, NoteTool.TAPE,
                                            NoteTool.SHAPE,
                                            -> liveBox = NoteBounds(
                                                pagePos.x.toDouble(), pagePos.y.toDouble(), 1.0, 1.0,
                                            )
                                            else -> Unit
                                        }
                                        change.consume()
                                    }
                                    PointerEventType.Move -> {
                                        if (activePointer != change.id || !change.pressed) continue
                                        val last = lastPage ?: pagePos
                                        val dx = (pagePos.x - last.x).toDouble()
                                        val dy = (pagePos.y - last.y).toDouble()
                                        movedDistance += kotlin.math.hypot(dx, dy).toFloat()
                                        when (effectiveTool) {
                                            NoteTool.PEN, NoteTool.PENCIL, NoteTool.HIGHLIGHTER -> {
                                                liveStroke?.add(
                                                    pagePos.x.toDouble(),
                                                    pagePos.y.toDouble(),
                                                    pressureOf(change.pressure, isStylus),
                                                )
                                                liveTick++
                                            }
                                            NoteTool.ERASER -> callbacks.onErase(
                                                pagePos.x.toDouble(), pagePos.y.toDouble(), false,
                                            )
                                            NoteTool.SELECT, NoteTool.MOVE -> {
                                                val id = dragElementId
                                                if (id != null && resizing) {
                                                    val selected = callbacks.selectedElement()
                                                    if (selected != null) {
                                                        val b = selected.bounds()
                                                        callbacks.onResizeElement(
                                                            id,
                                                            NoteBounds(
                                                                b.x, b.y,
                                                                (pagePos.x - b.x).coerceAtLeast(24.0),
                                                                (pagePos.y - b.y).coerceAtLeast(24.0),
                                                            ),
                                                            false,
                                                        )
                                                    }
                                                } else if (id != null && (dx != 0.0 || dy != 0.0)) {
                                                    callbacks.onDragElement(
                                                        id, dx, dy, movedDistance <= kotlin.math.hypot(dx, dy),
                                                    )
                                                }
                                            }
                                            NoteTool.TEXT, NoteTool.STICKY, NoteTool.TAPE,
                                            NoteTool.SHAPE,
                                            -> {
                                                val start = dragStartPage
                                                if (start != null) {
                                                    liveBox = NoteBounds.between(
                                                        start.x.toDouble(), start.y.toDouble(),
                                                        pagePos.x.toDouble(), pagePos.y.toDouble(),
                                                    )
                                                }
                                            }
                                            // Pan/zoom is owned by the
                                            // transform-gesture modifier.
                                            NoteTool.PAN -> Unit
                                            else -> Unit
                                        }
                                        lastPage = pagePos
                                        change.consume()
                                    }
                                    PointerEventType.Release, PointerEventType.Exit -> {
                                        if (activePointer != change.id) continue
                                        when (effectiveTool) {
                                            NoteTool.PEN, NoteTool.PENCIL, NoteTool.HIGHLIGHTER -> {
                                                liveStroke?.let { callbacks.onStrokeFinished(it) }
                                                liveStroke = null
                                                liveTick++
                                            }
                                            NoteTool.TEXT, NoteTool.STICKY, NoteTool.TAPE,
                                            NoteTool.SHAPE,
                                            -> {
                                                val box = liveBox
                                                liveBox = null
                                                if (box != null) {
                                                    // A tap places a default-size box.
                                                    val placed = if (box.width < 24 || box.height < 24) {
                                                        NoteBounds(box.x, box.y, 320.0, 140.0)
                                                    } else {
                                                        box
                                                    }
                                                    callbacks.onBoxCreated(placed)
                                                }
                                            }
                                            NoteTool.SELECT, NoteTool.MOVE -> {
                                                if (movedDistance < 6f) {
                                                    callbacks.onTapAt(
                                                        pagePos.x.toDouble(),
                                                        pagePos.y.toDouble(),
                                                    )
                                                }
                                            }
                                            else -> Unit
                                        }
                                        activePointer = null
                                        dragElementId = null
                                        resizing = false
                                        if (isStylus) {
                                            stylusDown = false
                                            lastStylusAtMs = now
                                        }
                                        change.consume()
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
                .pointerInput(page.id, tool) {
                    // Pinch zoom / two-finger pan, pan tool only: inking
                    // tools must never zoom under a resting palm.
                    if (tool == NoteTool.PAN) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(0.5f, 6f)
                            pan += panChange
                        }
                    }
                },
        ) {
            @Suppress("UNUSED_EXPRESSION")
            liveTick // redraw dependency for the live stroke
            val (scale, origin) = pageTransform(size, page, zoom, pan)
            liveStroke?.let { builder ->
                drawStrokePoints(
                    points = builder.points,
                    tool = builder.tool,
                    color = parseNoteColor(builder.color),
                    width = builder.width,
                    opacity = builder.opacity,
                    origin = origin,
                    scale = scale,
                )
            }
            liveBox?.let { box ->
                drawRect(
                    color = palette.primary,
                    topLeft = Offset(
                        origin.x + box.x.toFloat() * scale,
                        origin.y + box.y.toFloat() * scale,
                    ),
                    size = Size(box.width.toFloat() * scale, box.height.toFloat() * scale),
                    style = Stroke(
                        width = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    ),
                )
            }
        }
    }
}

private const val PALM_REJECT_MS: Long = 350L

/** Fit-to-canvas scale + page origin for [zoom]/[pan]; both draw
 * layers must agree exactly or live ink drifts from the page. */
private fun pageTransform(
    canvasSize: Size,
    page: NotePage,
    zoom: Float,
    pan: Offset,
): Pair<Float, Offset> {
    val fit = min(
        canvasSize.width / page.width.toFloat(),
        canvasSize.height / page.height.toFloat(),
    ).coerceAtLeast(0.01f)
    val scale = fit * zoom
    val origin = Offset(
        (canvasSize.width - page.width.toFloat() * scale) / 2f + pan.x,
        (canvasSize.height - page.height.toFloat() * scale) / 2f + pan.y,
    )
    return scale to origin
}

/** Finger pressure is meaningless on most devices; centre it at 0.5. */
private fun pressureOf(rawPressure: Float, isStylus: Boolean): Double =
    if (isStylus && rawPressure > 0f) rawPressure.toDouble().coerceIn(0.0, 1.0) else 0.5

private fun DrawScope.pageOffset(origin: Offset, scale: Float, x: Double, y: Double): Offset =
    Offset(origin.x + x.toFloat() * scale, origin.y + y.toFloat() * scale)

fun DrawScope.drawPage(
    page: NotePage,
    origin: Offset,
    scale: Float,
    selectedElementId: String?,
    mediaBitmaps: Map<String, ImageBitmap>,
    textMeasurer: TextMeasurer,
    selectionColor: Color,
) {
    val paper = parseNoteColor(NotePaperPair.paper(page.paperMode), Color.White)
    val ink = parseNoteColor(NotePaperPair.ink(page.paperMode))
    val pageSize = Size(page.width.toFloat() * scale, page.height.toFloat() * scale)
    // Paper sheet with a hairline edge (Bound Edition).
    drawRect(color = paper, topLeft = origin, size = pageSize)
    drawRect(
        color = if (page.paperMode == NotePaperMode.DARK) Color(0xFF433F3A) else Color(0xFFDDD9CF),
        topLeft = origin,
        size = pageSize,
        style = Stroke(width = 1f),
    )
    clipRect(origin.x, origin.y, origin.x + pageSize.width, origin.y + pageSize.height) {
        page.background?.let { src ->
            mediaBitmaps[src]?.let { bitmap ->
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(origin.x.toInt(), origin.y.toInt()),
                    dstSize = IntSize(pageSize.width.toInt(), pageSize.height.toInt()),
                )
            }
        }
        if (page.background == null) {
            drawTemplate(page, origin, scale, ink)
        }
        for (element in page.elements) {
            drawElement(element, origin, scale, mediaBitmaps, textMeasurer, ink)
        }
        val selected = page.elements.firstOrNull { it.id == selectedElementId }
        if (selected != null) {
            val b = selected.bounds().inflated(6.0)
            drawRect(
                color = selectionColor,
                topLeft = pageOffset(origin, scale, b.x, b.y),
                size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
            )
            // Resize handle, bottom-right.
            val handle = pageOffset(origin, scale, b.right, b.bottom)
            drawCircle(color = selectionColor, radius = 9f, center = handle)
            drawCircle(color = Color.White, radius = 4f, center = handle)
        }
    }
}

private fun DrawScope.drawTemplate(page: NotePage, origin: Offset, scale: Float, ink: Color) {
    val alpha = (page.templateOpacity.coerceIn(0, 100) / 100f) * 0.18f
    if (alpha <= 0f || page.template == PageTemplate.BLANK) return
    val line = ink.copy(alpha = alpha)
    val w = page.width
    val h = page.height
    fun hLine(y: Double, color: Color = line, width: Float = 1f) {
        drawLine(
            color,
            pageOffset(origin, scale, 0.0, y),
            pageOffset(origin, scale, w, y),
            strokeWidth = width,
        )
    }
    fun vLine(x: Double, color: Color = line, width: Float = 1f) {
        drawLine(
            color,
            pageOffset(origin, scale, x, 0.0),
            pageOffset(origin, scale, x, h),
            strokeWidth = width,
        )
    }
    when (page.template) {
        PageTemplate.LINED -> {
            var y = 72.0
            while (y < h) { hLine(y); y += 36.0 }
            vLine(72.0, ink.copy(alpha = alpha * 1.6f))
        }
        PageTemplate.GRID, PageTemplate.GRAPH -> {
            val step = if (page.template == PageTemplate.GRAPH) 24.0 else 36.0
            var x = step
            while (x < w) { vLine(x); x += step }
            var y = step
            while (y < h) { hLine(y); y += step }
            if (page.template == PageTemplate.GRAPH) {
                vLine(w / 2, ink.copy(alpha = alpha * 2.2f), 1.5f)
                hLine(h / 2, ink.copy(alpha = alpha * 2.2f), 1.5f)
            }
        }
        PageTemplate.DOTTED -> {
            var y = 36.0
            while (y < h) {
                var x = 36.0
                while (x < w) {
                    drawCircle(line, radius = max(1f, 1.6f * scale), center = pageOffset(origin, scale, x, y))
                    x += 36.0
                }
                y += 36.0
            }
        }
        PageTemplate.CORNELL -> {
            var y = 72.0
            while (y < h - 180) { hLine(y); y += 36.0 }
            vLine(w * 0.32, ink.copy(alpha = alpha * 1.8f), 1.5f)
            hLine(h - 180, ink.copy(alpha = alpha * 1.8f), 1.5f)
        }
        PageTemplate.CHECKLIST -> {
            var y = 72.0
            while (y < h) {
                hLine(y)
                drawRect(
                    color = line,
                    topLeft = pageOffset(origin, scale, 48.0, y - 26.0),
                    size = Size(20f * scale, 20f * scale),
                    style = Stroke(width = 1.5f),
                )
                y += 44.0
            }
        }
        PageTemplate.MUSIC -> {
            var staff = 96.0
            while (staff + 64 < h) {
                for (i in 0..4) hLine(staff + i * 16.0)
                staff += 160.0
            }
        }
        PageTemplate.BLANK -> Unit
    }
}

private fun DrawScope.drawElement(
    element: NoteElement,
    origin: Offset,
    scale: Float,
    mediaBitmaps: Map<String, ImageBitmap>,
    textMeasurer: TextMeasurer,
    paperInk: Color,
) {
    when (element) {
        is NoteElement.Stroke -> drawStrokePoints(
            points = element.points,
            tool = element.tool,
            color = parseNoteColor(element.color, paperInk),
            width = element.width,
            opacity = element.opacity,
            origin = origin,
            scale = scale,
        )
        is NoteElement.TextBox -> drawBoxedText(
            text = element.text,
            bounds = element.bounds(),
            fontSize = element.fontSize,
            color = parseNoteColor(element.color, paperInk),
            bold = element.bold,
            italic = element.italic,
            align = element.align,
            origin = origin,
            scale = scale,
            textMeasurer = textMeasurer,
        )
        is NoteElement.Sticky -> {
            val b = element.bounds()
            drawRoundRect(
                color = parseNoteColor(element.color, Color(0xFFFDE68A)),
                topLeft = pageOffset(origin, scale, b.x, b.y),
                size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                cornerRadius = CornerRadius(10f * scale, 10f * scale),
            )
            drawBoxedText(
                text = element.text,
                bounds = b.inflated(-14.0),
                fontSize = 19.0,
                color = Color(0xFF1F2937),
                bold = false,
                italic = false,
                align = TextAlign.LEFT,
                origin = origin,
                scale = scale,
                textMeasurer = textMeasurer,
            )
        }
        is NoteElement.Tape -> {
            val b = element.bounds()
            val fill = parseNoteColor(element.color, Color(0xFFBFDBFE))
            if (element.revealed) {
                drawRoundRect(
                    color = fill.copy(alpha = 0.18f),
                    topLeft = pageOffset(origin, scale, b.x, b.y),
                    size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                    cornerRadius = CornerRadius(8f * scale, 8f * scale),
                )
                drawRoundRect(
                    color = fill.copy(alpha = 0.8f),
                    topLeft = pageOffset(origin, scale, b.x, b.y),
                    size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                    cornerRadius = CornerRadius(8f * scale, 8f * scale),
                    style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                )
            } else {
                drawRoundRect(
                    color = fill.copy(alpha = 0.92f),
                    topLeft = pageOffset(origin, scale, b.x, b.y),
                    size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                    cornerRadius = CornerRadius(8f * scale, 8f * scale),
                )
                element.label?.takeIf { it.isNotBlank() }?.let { label ->
                    drawBoxedText(
                        text = label,
                        bounds = b.inflated(-10.0),
                        fontSize = 17.0,
                        color = Color(0xFF1F2937),
                        bold = true,
                        italic = false,
                        align = TextAlign.CENTER,
                        origin = origin,
                        scale = scale,
                        textMeasurer = textMeasurer,
                    )
                }
            }
        }
        is NoteElement.Shape -> drawShape(element, origin, scale, paperInk)
        is NoteElement.ImageBox -> {
            val b = element.bounds()
            val bitmap = mediaBitmaps[element.src]
            if (bitmap != null) {
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(
                        (origin.x + b.x.toFloat() * scale).toInt(),
                        (origin.y + b.y.toFloat() * scale).toInt(),
                    ),
                    dstSize = IntSize(
                        (b.width.toFloat() * scale).toInt().coerceAtLeast(1),
                        (b.height.toFloat() * scale).toInt().coerceAtLeast(1),
                    ),
                )
            } else {
                drawRect(
                    color = paperInk.copy(alpha = 0.35f),
                    topLeft = pageOffset(origin, scale, b.x, b.y),
                    size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                    style = Stroke(width = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                )
                drawBoxedText(
                    text = element.alt ?: "Image",
                    bounds = b.inflated(-10.0),
                    fontSize = 16.0,
                    color = paperInk.copy(alpha = 0.7f),
                    bold = false,
                    italic = true,
                    align = TextAlign.CENTER,
                    origin = origin,
                    scale = scale,
                    textMeasurer = textMeasurer,
                )
            }
        }
        is NoteElement.AudioBox -> {
            val b = element.bounds()
            drawRoundRect(
                color = Color(0xFFF2EDE2),
                topLeft = pageOffset(origin, scale, b.x, b.y),
                size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                cornerRadius = CornerRadius(14f * scale, 14f * scale),
            )
            drawRoundRect(
                color = Color(0xFFDDD9CF),
                topLeft = pageOffset(origin, scale, b.x, b.y),
                size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale),
                cornerRadius = CornerRadius(14f * scale, 14f * scale),
                style = Stroke(width = 1f),
            )
            // Play triangle.
            val cx = origin.x + (b.x + 34).toFloat() * scale
            val cy = origin.y + (b.y + b.height / 2).toFloat() * scale
            val r = 14f * scale
            val triangle = Path().apply {
                moveTo(cx - r * 0.6f, cy - r)
                lineTo(cx + r, cy)
                lineTo(cx - r * 0.6f, cy + r)
                close()
            }
            drawPath(triangle, color = Color(0xFFC1282E))
            // Waveform bars.
            val waveLeft = b.x + 64
            val waveWidth = max(10.0, b.width - 84)
            val bars = element.waveform.ifEmpty { List(24) { 0.25 } }
            val barStep = waveWidth / bars.size
            bars.forEachIndexed { index, peak ->
                val barHeight = (6 + peak.coerceIn(0.0, 1.0) * (b.height - 44))
                val x = waveLeft + index * barStep + barStep / 2
                drawLine(
                    color = Color(0xFF8A4ADA),
                    start = pageOffset(origin, scale, x, b.centerY - barHeight / 2 + 8),
                    end = pageOffset(origin, scale, x, b.centerY + barHeight / 2 + 8),
                    strokeWidth = max(2f, (barStep * 0.55).toFloat() * scale),
                    cap = StrokeCap.Round,
                )
            }
            drawBoxedText(
                text = element.label,
                bounds = NoteBounds(b.x + 64, b.y + 8, max(10.0, b.width - 84), 28.0),
                fontSize = 16.0,
                color = Color(0xFF1F2937),
                bold = true,
                italic = false,
                align = TextAlign.LEFT,
                origin = origin,
                scale = scale,
                textMeasurer = textMeasurer,
            )
        }
    }
}

private fun DrawScope.drawShape(
    element: NoteElement.Shape,
    origin: Offset,
    scale: Float,
    paperInk: Color,
) {
    val b = element.bounds()
    val topLeft = pageOffset(origin, scale, b.x, b.y)
    val size = Size(b.width.toFloat() * scale, b.height.toFloat() * scale)
    val strokeColor = parseNoteColor(element.stroke, paperInk)
    val stroke = Stroke(
        width = max(1f, element.strokeWidth.toFloat() * scale),
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val fill = element.fill?.let { parseNoteColor(it, Color.Transparent) }
    when (element.shape) {
        ShapeKind.RECT -> {
            if (fill != null) drawRect(fill, topLeft, size)
            drawRect(strokeColor, topLeft, size, style = stroke)
        }
        ShapeKind.ELLIPSE -> {
            if (fill != null) drawOval(fill, topLeft, size)
            drawOval(strokeColor, topLeft, size, style = stroke)
        }
        ShapeKind.LINE, ShapeKind.ARROW -> {
            val start = pageOffset(origin, scale, b.x, b.y)
            val end = pageOffset(origin, scale, b.right, b.bottom)
            drawLine(strokeColor, start, end, strokeWidth = stroke.width, cap = StrokeCap.Round)
            if (element.shape == ShapeKind.ARROW) {
                val angle = atan2(end.y - start.y, end.x - start.x)
                val head = max(12f, 18f * scale)
                for (spread in listOf(2.65f, -2.65f)) {
                    drawLine(
                        strokeColor,
                        end,
                        Offset(
                            end.x + head * cos(angle + spread),
                            end.y + head * sin(angle + spread),
                        ),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawBoxedText(
    text: String,
    bounds: NoteBounds,
    fontSize: Double,
    color: Color,
    bold: Boolean,
    italic: Boolean,
    align: TextAlign,
    origin: Offset,
    scale: Float,
    textMeasurer: TextMeasurer,
) {
    if (text.isBlank() || bounds.width <= 0 || bounds.height <= 0) return
    val style = TextStyle(
        color = color,
        // Canvas coordinates are px; TextStyle fontSize is sp,
        // which Compose multiplies by density * fontScale.
        // Passing fontSize*scale as sp rendered page text
        // density x too large (and 2x again at 200% system
        // text), re-wrapping/clipping inside its box — the
        // same bug the print preview fixed in
        // previewFontSizeSp. Page text is paper: divide both
        // back out so rendered px = fontSize * scale exactly.
        fontSize = canvasTextSizeSp(
            fontSize, scale, density, fontScale,
        ).sp,
        lineHeight = canvasTextSizeSp(
            fontSize * 1.35, scale, density, fontScale,
        ).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        textAlign = when (align) {
            TextAlign.LEFT -> ComposeTextAlign.Left
            TextAlign.CENTER -> ComposeTextAlign.Center
            TextAlign.RIGHT -> ComposeTextAlign.Right
        },
    )
    val layout = textMeasurer.measure(
        text = text,
        style = style,
        constraints = Constraints(
            maxWidth = (bounds.width * scale).toInt().coerceAtLeast(1),
            maxHeight = (bounds.height * scale).toInt().coerceAtLeast(1),
        ),
    )
    drawText(
        textLayoutResult = layout,
        topLeft = pageOffset(origin, scale, bounds.x, bounds.y),
    )
}

fun DrawScope.drawStrokePoints(
    points: List<io.github.frxdwashere.knowly.feature.notebooks.model.InkPoint>,
    tool: InkTool,
    color: Color,
    width: Double,
    opacity: Double,
    origin: Offset,
    scale: Float,
) {
    if (points.isEmpty()) return
    val alpha = InkGeometry.opacityFor(tool, opacity).toFloat()
    val inkColor = color.copy(alpha = alpha)
    if (points.size == 1) {
        val point = points[0]
        val radius = InkGeometry.widthAt(tool, width, point.pressure).toFloat() * scale / 2f
        drawCircle(
            color = inkColor,
            radius = max(1f, radius),
            center = pageOffset(origin, scale, point.x, point.y),
        )
        return
    }
    // Midpoint-quadratic segments, width from mean pressure per segment so
    // stylus pressure visibly tapers the line. One Path reused across
    // segments (reset between draws; drawPath does not retain it) —
    // a fresh Path per segment allocated on every redraw of every
    // stroke on the page.
    val path = Path()
    for ((start, control, end) in InkGeometry.quadraticSegments(points)) {
        path.reset()
        path.moveTo(origin.x + start.x.toFloat() * scale, origin.y + start.y.toFloat() * scale)
        path.quadraticTo(
            origin.x + control.x.toFloat() * scale,
            origin.y + control.y.toFloat() * scale,
            origin.x + end.x.toFloat() * scale,
            origin.y + end.y.toFloat() * scale,
        )
        val pressure = (start.pressure + control.pressure + end.pressure) / 3
        drawPath(
            path = path,
            color = inkColor,
            style = Stroke(
                width = max(0.8f, InkGeometry.widthAt(tool, width, pressure).toFloat() * scale),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

/**
 * Canvas text size in sp for a page-unit [fontSize] at [scale]
 * canvas px per page unit. Compose converts sp to px by
 * multiplying by [density] * [fontScale], so both divide back
 * out: rendered px is exactly fontSize * scale, matching the
 * stored page geometry and independent of system font scale
 * (the page is paper; zoom is the magnification control).
 * Degenerate density/fontScale fall back to the px size.
 */
internal fun canvasTextSizeSp(
    fontSize: Double,
    scale: Float,
    density: Float,
    fontScale: Float,
): Float {
    val divisor = density.toDouble() * fontScale.toDouble()
    val px = fontSize * scale
    return (if (divisor > 0.0) px / divisor else px).toFloat()
}

/**
 * Elements a screen reader may hear about, in reading order
 * (top-to-bottom, then left-to-right). Handwriting strokes are
 * excluded (summarised as a count by the caller); blank text
 * boxes carry nothing to announce. An element whose centre sits
 * under a hidden study tape is withheld: the tape's whole point
 * is hiding that content until reveal, and the canvas summary
 * must not leak the answer to TalkBack users before they tap
 * to reveal it. The tape itself stays, so its hidden/revealed
 * state is announced.
 */
internal fun accessibleNotebookElements(
    elements: List<NoteElement>,
): List<NoteElement> {
    val hiddenTapes = elements.filterIsInstance<NoteElement.Tape>()
        .filter { !it.revealed }
    return elements
        .filter { element ->
            when {
                element is NoteElement.Stroke -> false
                element is NoteElement.Tape -> true
                hiddenTapes.any { tape ->
                    val b = element.bounds()
                    tape.bounds().contains(b.centerX, b.centerY)
                } -> false
                element is NoteElement.TextBox ->
                    element.text.isNotBlank()
                else -> true
            }
        }
        .sortedWith(
            compareBy<NoteElement> { it.bounds().y }
                .thenBy { it.bounds().x },
        )
}

/**
 * Join element descriptions into one canvas announcement,
 * capped so a dense page does not produce an unbounded
 * TalkBack utterance. [moreDescription] is the caller's
 * localised "and N more elements" for the omitted tail;
 * it is only appended when something was actually omitted.
 */
internal fun canvasAccessibilitySummary(
    base: String,
    elementDescriptions: List<String>,
    moreDescription: (Int) -> String,
    maxElements: Int = 12,
): String {
    val shown = elementDescriptions
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (shown.isEmpty()) return base
    val parts = shown.take(maxElements).toMutableList()
    val omitted = shown.size - parts.size
    if (omitted > 0) parts += moreDescription(omitted)
    return base + " " + parts.joinToString(". ") + "."
}
