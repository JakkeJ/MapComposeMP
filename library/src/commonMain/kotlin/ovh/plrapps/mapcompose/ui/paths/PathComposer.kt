package ovh.plrapps.mapcompose.ui.paths

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathEffect.Companion.dashPathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext
import ovh.plrapps.mapcompose.ui.layout.grid
import ovh.plrapps.mapcompose.ui.paths.model.Cap
import ovh.plrapps.mapcompose.ui.paths.model.PatternItem
import ovh.plrapps.mapcompose.ui.state.CircleLayerState
import ovh.plrapps.mapcompose.ui.state.DrawablePathState
import ovh.plrapps.mapcompose.ui.state.MapFade
import ovh.plrapps.mapcompose.ui.state.MapMask
import ovh.plrapps.mapcompose.ui.state.PathState
import ovh.plrapps.mapcompose.ui.state.ZoomPanRotateState
import ovh.plrapps.mapcompose.utils.Point
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Draws every path, circle layer and the mask in one canvas, in z-index order.
 *
 * Each path is built once and kept: it is built again only when its points change, when the
 * zoom crosses a power of two (paths are simplified to suit the zoom) or when the view moves so
 * far that coordinates would lose float precision. Panning and zooming in between only redraw
 * the kept paths, and anything outside the view is skipped.
 *
 * @param modifier the canvas' modifier
 * @param zoomPRState the map's scale, scroll and rotation
 * @param pathState the paths and circle layers to draw
 * @param mask when set, covers everything outside its outline
 * @param fade when set, fades everything below it into one colour outside its outline; nothing is
 * drawn until its image is ready, so the map never shows without it first
 */
@Composable
internal fun PathComposer(
    modifier: Modifier,
    zoomPRState: ZoomPanRotateState,
    pathState: PathState,
    mask: MapMask? = null,
    fade: MapFade? = null,
) {
    val layers by remember(pathState) {
        derivedStateOf {
            (pathState.pathState.values + pathState.circleState.values).sortedBy(::zIndexOf)
        }
    }
    val detail by remember(zoomPRState) { derivedStateOf { detailLevel(zoomPRState.scale) } }
    val origin by remember(zoomPRState) {
        derivedStateOf {
            val step = grid / 2.0.pow(detail)
            IntOffset(
                (floor(zoomPRState.scrollX / zoomPRState.scale / step) * step).toInt(),
                (floor(zoomPRState.scrollY / zoomPRState.scale / step) * step).toInt(),
            )
        }
    }
    val store = remember(pathState) { PathStore() }

    LaunchedEffect(store) {
        snapshotFlow {
            val level = detail
            val base = origin
            val paths = layers.filterIsInstance<DrawablePathState>()
            paths.forEachIndexed { i, state -> state.drawOrder.update { i } }
            BuildRequest(
                base,
                paths.map { state ->
                    val epsilon = if (state.simplify == 0f) 0.0 else state.simplify / 2.0.pow(level)
                    PathRequest(state, state.pathData, state.offsetAndCount, epsilon)
                }
            )
        }.collectLatest { request -> store.build(request) }
    }

    LaunchedEffect(store, fade?.points, fade?.relativeDistance, fade?.color, zoomPRState.fullWidth, zoomPRState.fullHeight) {
        store.fadeImage = fade?.let {
            withContext(Dispatchers.Default) {
                buildFadeImage(it.points, it.relativeDistance, it.color, zoomPRState.fullWidth.toFloat(), zoomPRState.fullHeight.toFloat())
            }
        }
    }

    val density = LocalDensity.current

    Canvas(modifier = modifier.fillMaxSize()) {
        val built = store.built
        val fadeImage = store.fadeImage
        if (fade != null && fadeImage == null) return@Canvas
        val scale = zoomPRState.scale
        val scrollX = zoomPRState.scrollX
        val scrollY = zoomPRState.scrollY
        val pivotX = zoomPRState.pivotX
        val pivotY = zoomPRState.pivotY
        val view = visibleBox(size.width, size.height, scale, scrollX, scrollY, zoomPRState.rotation, pivotX, pivotY)

        withTransform({
            rotate(degrees = zoomPRState.rotation, pivot = Offset(pivotX.toFloat(), pivotY.toFloat()))
        }) {
            drawIntoCanvas { canvas ->
                fun drawLayer(layer: Any) {
                    if (layer is DrawablePathState) {
                        val path = built.paths[layer.id]?.takeIf { it.state === layer } ?: return
                        if (!layer.visible) return
                        drawPath(canvas, path, layer, built.origin, scale, scrollX, scrollY, view, zoomPRState.fullWidth, density)
                    } else if (layer is CircleLayerState) {
                        drawCircles(canvas, layer, scale, scrollX, scrollY, view)
                    }
                }
                if (fade == null || fadeImage == null) {
                    layers.forEach(::drawLayer)
                } else {
                    val (below, above) = layers.partition { zIndexOf(it) < fade.zIndex }
                    below.forEach(::drawLayer)
                    drawFade(canvas, store, fadeImage, fade.color, scale, scrollX, scrollY, view)
                    val kept = below.filter { idOf(it) in fade.kept }
                    if (kept.isNotEmpty()) {
                        outsideOf(canvas, fadeImage.outline, scale, scrollX, scrollY) { kept.forEach(::drawLayer) }
                    }
                    above.forEach(::drawLayer)
                }
                if (mask != null) drawMask(canvas, store, mask, zoomPRState, scale, scrollX, scrollY)
            }
        }
    }
}

/** Where a path or a layer of circles is drawn among the others. */
private fun zIndexOf(layer: Any): Float = if (layer is DrawablePathState) layer.zIndex else (layer as CircleLayerState).zIndex

/** The id of a path or a layer of circles. */
private fun idOf(layer: Any): String = if (layer is DrawablePathState) layer.id else (layer as CircleLayerState).id

/**
 * The power of two at or above [scale], as an exponent: paths are simplified for this zoom, so
 * they need building again only when the zoom crosses a power of two.
 */
private fun detailLevel(scale: Double): Int = ceil(log2(scale.coerceAtLeast(1e-9))).toInt()

/** The paths a build should make, with the origin their points are measured from. */
private data class BuildRequest(val origin: IntOffset, val paths: List<PathRequest>)

/** What a path is built from; when none of it changed, the kept path is drawn as it is. */
private data class PathRequest(
    val state: DrawablePathState,
    val pathData: PathData,
    val offsetAndCount: IntOffset,
    val epsilon: Double,
)

/**
 * A path ready to draw, with the paints it is drawn with, reused from frame to frame.
 *
 * @property state the path's state, to tell a path that was removed and added again
 * @property request what it was built from
 * @property path its points relative to the build's origin
 */
private class BuiltPath(val state: DrawablePathState, val request: PathRequest, val path: Path) {
    val stroke = Paint().apply {
        style = PaintingStyle.Stroke
        strokeJoin = StrokeJoin.Round
    }
    val fill = Paint().apply { style = PaintingStyle.Fill }
    var effectKey: Any? = null
}

/** The built paths by id, all measured from [origin]. */
private class BuiltPaths(val origin: IntOffset, val paths: Map<String, BuiltPath>)

/** Keeps the built paths and the mask's path between frames. */
private class PathStore {
    var built by mutableStateOf(BuiltPaths(IntOffset.Zero, emptyMap()))
    var maskKey: Any? = null
    var maskPath: Path? = null
    val maskPaint = Paint().apply { style = PaintingStyle.Fill }
    var fadeImage by mutableStateOf<FadeImage?>(null)
    val fadePaint = Paint().apply {
        style = PaintingStyle.Fill
        filterQuality = FilterQuality.Low
    }
    val fadeLayerPaint = Paint()

    /**
     * Builds the paths in [request] off the main thread, keeping every path whose points,
     * simplification and origin did not change, then shows them all at once.
     */
    suspend fun build(request: BuildRequest) {
        val old = built
        val sameOrigin = old.origin == request.origin
        val next = withContext(Dispatchers.Default) {
            val out = HashMap<String, BuiltPath>(request.paths.size * 2)
            for (wanted in request.paths) {
                val kept = old.paths[wanted.state.id]
                if (sameOrigin && kept != null && kept.state === wanted.state && kept.request == wanted) {
                    out[wanted.state.id] = kept
                    continue
                }
                yield()
                val path = generatePath(
                    pathData = wanted.pathData,
                    offset = wanted.offsetAndCount.x,
                    count = wanted.offsetAndCount.y,
                    epsilon = wanted.epsilon,
                    x0 = request.origin.x,
                    y0 = request.origin.y,
                    onNewDecimatedPath = { wanted.state.currentDecimatedPath.value = it }
                )
                out[wanted.state.id] = BuiltPath(wanted.state, wanted, path)
            }
            BuiltPaths(request.origin, out)
        }
        built = next
    }
}

/**
 * The part of the map in view, in map pixels at scale 1, as left, top, right and bottom: the
 * box around the screen's corners taken back through the rotation, scroll and scale.
 */
private fun visibleBox(
    width: Float,
    height: Float,
    scale: Double,
    scrollX: Double,
    scrollY: Double,
    rotation: Float,
    pivotX: Double,
    pivotY: Double,
): DoubleArray {
    val angle = -rotation * PI / 180
    val c = cos(angle)
    val s = sin(angle)
    val box = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
    for ((x, y) in listOf(0.0 to 0.0, width.toDouble() to 0.0, 0.0 to height.toDouble(), width.toDouble() to height.toDouble())) {
        val dx = x - pivotX
        val dy = y - pivotY
        val mx = (pivotX + dx * c - dy * s + scrollX) / scale
        val my = (pivotY + dx * s + dy * c + scrollY) / scale
        box[0] = min(box[0], mx)
        box[1] = min(box[1], my)
        box[2] = max(box[2], mx)
        box[3] = max(box[3], my)
    }
    return box
}

/** Whether a box, grown by [margin] on every side, overlaps the [view] from [visibleBox]. */
private fun overlaps(view: DoubleArray, left: Double, top: Double, right: Double, bottom: Double, margin: Double): Boolean =
    right + margin >= view[0] && left - margin <= view[2] && bottom + margin >= view[1] && top - margin <= view[3]

/**
 * Draws one path, filled and stroked as its state says, unless it is outside the view.
 *
 * @param canvas the canvas, already rotated
 * @param built the path and its paints
 * @param state the path's colours, width, cap and pattern
 * @param origin the point in map pixels the path's points are measured from
 * @param scale the map's scale
 * @param scrollX the map's horizontal scroll in pixels
 * @param scrollY the map's vertical scroll in pixels
 * @param view the part of the map in view, from [visibleBox]
 * @param fullWidth the map's full width in pixels at scale 1
 * @param density the screen density, for widths given in dp
 */
private fun drawPath(
    canvas: Canvas,
    built: BuiltPath,
    state: DrawablePathState,
    origin: IntOffset,
    scale: Double,
    scrollX: Double,
    scrollY: Double,
    view: DoubleArray,
    fullWidth: Int,
    density: Density,
) {
    val mapWidth = state.relativeWidth?.let { it * fullWidth }
    val strokeWidth = mapWidth ?: (with(density) { state.width.toPx() } / scale)
    val (topLeft, bottomRight) = state.pathData.boundingBox
    if (!overlaps(view, topLeft.x, topLeft.y, bottomRight.x, bottomRight.y, strokeWidth)) return

    val fillColor = state.fillColor
    val drawsFill = fillColor != null && fillColor.alpha > 0f
    val drawsStroke = state.color.alpha > 0f && strokeWidth > 0
    if (!drawsFill && !drawsStroke) return

    canvas.save()
    canvas.translate((-scrollX + origin.x * scale).toFloat(), (-scrollY + origin.y * scale).toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    if (drawsFill) {
        built.fill.color = fillColor
        canvas.drawPath(built.path, built.fill)
    }
    if (drawsStroke) {
        val paint = built.stroke
        paint.color = state.color
        paint.strokeWidth = strokeWidth.toFloat()
        paint.strokeCap = when (state.cap) {
            Cap.Butt -> StrokeCap.Butt
            Cap.Round -> StrokeCap.Round
            Cap.Square -> StrokeCap.Square
        }
        val pattern = state.pattern
        if (pattern == null) {
            paint.pathEffect = null
        } else {
            val widthPx = (strokeWidth * scale).toFloat()
            val key = Triple(pattern, widthPx, scale)
            if (built.effectKey != key) {
                paint.pathEffect = makePathEffect(pattern, strokeWidthPx = widthPx, scale = scale.toFloat(), density)
                built.effectKey = key
            }
        }
        canvas.drawPath(built.path, paint)
    }
    canvas.restore()
}

/**
 * Draws a layer of circles as round points, one call for each size of circle in it, skipping
 * sizes outside the view and the whole layer when its circles would be smaller on screen than
 * the layer's [CircleLayerState.minRadiusPx].
 *
 * @param canvas the canvas, already rotated
 * @param layer the circles
 * @param scale the map's scale
 * @param scrollX the map's horizontal scroll in pixels
 * @param scrollY the map's vertical scroll in pixels
 * @param view the part of the map in view, from [visibleBox]
 */
private fun drawCircles(
    canvas: Canvas,
    layer: CircleLayerState,
    scale: Double,
    scrollX: Double,
    scrollY: Double,
    view: DoubleArray,
) {
    if (layer.largestRadius * scale < layer.minRadiusPx) return
    canvas.save()
    canvas.translate((-scrollX).toFloat(), (-scrollY).toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    layer.sizes.forEachIndexed { i, (radius, points) ->
        val box = layer.boxes[i]
        if (!overlaps(view, box[0].toDouble(), box[1].toDouble(), box[2].toDouble(), box[3].toDouble(), radius.toDouble())) return@forEachIndexed
        canvas.drawRoundPoints(points, layer.paints[i])
    }
    canvas.restore()
}

/**
 * Covers everything outside the mask's outline in its colour, drawn once over all paths and
 * circles, so nothing shows beyond the outline: one filled shape costs far less than limiting
 * every path's drawing to the outline.
 *
 * @param canvas the canvas, already rotated
 * @param store where the mask's path is kept between frames
 * @param mask the outline and colour
 * @param zoomPRState the map's full size
 * @param scale the map's scale
 * @param scrollX the map's horizontal scroll in pixels
 * @param scrollY the map's vertical scroll in pixels
 */
private fun drawMask(
    canvas: Canvas,
    store: PathStore,
    mask: MapMask,
    zoomPRState: ZoomPanRotateState,
    scale: Double,
    scrollX: Double,
    scrollY: Double,
) {
    val width = zoomPRState.fullWidth.toFloat()
    val height = zoomPRState.fullHeight.toFloat()
    val key = Triple(mask, width, height)
    val path = store.maskPath?.takeIf { store.maskKey == key } ?: Path().apply {
        val reach = 10 * maxOf(width, height)
        fillType = PathFillType.EvenOdd
        moveTo(-reach, -reach)
        lineTo(width + reach, -reach)
        lineTo(width + reach, height + reach)
        lineTo(-reach, height + reach)
        close()
        mask.points.forEachIndexed { i, (x, y) ->
            val px = (x * width).toFloat()
            val py = (y * height).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }.also {
        store.maskPath = it
        store.maskKey = key
    }
    canvas.save()
    canvas.translate((-scrollX).toFloat(), (-scrollY).toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    store.maskPaint.color = mask.color
    canvas.drawPath(path, store.maskPaint)
    canvas.restore()
}

/**
 * Draws a fade: its image around the outline and the solid colour beyond. The two overlap, so a
 * fade that never gets solid is put together on a layer of its own and laid over the map once.
 *
 * @param canvas the canvas, already rotated
 * @param store where the fade's paints are kept between frames
 * @param fade the fade's image and shapes
 * @param color the colour, whose alpha is how strong the fade gets
 * @param scale the map's scale
 * @param scrollX the map's horizontal scroll in pixels
 * @param scrollY the map's vertical scroll in pixels
 * @param view the part of the map in view, from [visibleBox]
 */
private fun drawFade(
    canvas: Canvas,
    store: PathStore,
    fade: FadeImage,
    color: Color,
    scale: Double,
    scrollX: Double,
    scrollY: Double,
    view: DoubleArray,
) {
    val seeThrough = color.alpha < 1f
    canvas.save()
    canvas.translate((-scrollX).toFloat(), (-scrollY).toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    if (seeThrough) {
        store.fadeLayerPaint.alpha = color.alpha
        canvas.saveLayer(Rect(view[0].toFloat(), view[1].toFloat(), view[2].toFloat(), view[3].toFloat()), store.fadeLayerPaint)
    }
    store.fadePaint.color = color.copy(alpha = 1f)
    canvas.drawPath(fade.around, store.fadePaint)
    canvas.save()
    canvas.translate(fade.bounds.left, fade.bounds.top)
    canvas.scale(fade.bounds.width / fade.image.width, fade.bounds.height / fade.image.height)
    canvas.drawImageRect(
        image = fade.image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(fade.image.width, fade.image.height),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(fade.image.width, fade.image.height),
        paint = store.fadePaint,
    )
    canvas.restore()
    if (seeThrough) canvas.restore()
    canvas.restore()
}

/**
 * Draws something only where it lies outside an outline.
 *
 * @param canvas the canvas, already rotated
 * @param outline the outline in map pixels
 * @param scale the map's scale
 * @param scrollX the map's horizontal scroll in pixels
 * @param scrollY the map's vertical scroll in pixels
 * @param draw draws on the canvas as it was given
 */
private fun outsideOf(canvas: Canvas, outline: Path, scale: Double, scrollX: Double, scrollY: Double, draw: () -> Unit) {
    canvas.save()
    canvas.translate((-scrollX).toFloat(), (-scrollY).toFloat())
    canvas.scale(scale.toFloat(), scale.toFloat())
    canvas.clipPath(outline, ClipOp.Difference)
    canvas.scale((1 / scale).toFloat(), (1 / scale).toFloat())
    canvas.translate(scrollX.toFloat(), scrollY.toFloat())
    draw()
    canvas.restore()
}

/**
 * Once an instance of [PathData] is created, [data] shall not have structural modifications for
 * subList to work (see [List.subList] doc). */
class PathData internal constructor(
    internal val data: List<Point>,
    internal val boundingBox: Pair<Point, Point>,     // topLeft, bottomRight
    /** Where each ring after the first starts in [data]; empty for a single line or outline. */
    internal val ringStarts: List<Int> = emptyList()
) {
    val size: Int
        get() = data.size
}

/**
 * This class isn't thread-safe.
 * Public methods shouldn't be invoked concurrently.
 */
@Suppress("unused")
class PathDataBuilder internal constructor(
    private val fullWidth: Int,
    private val fullHeight: Int
) {
    private val points = mutableListOf<Point>()
    private val ringStarts = mutableListOf<Int>()
    private var xMin: Double? = null
    private var xMax: Double? = null
    private var yMin: Double? = null
    private var yMax: Double? = null

    /**
     * Add a point to the path. Values are relative coordinates (in range [0f..1f]).
     */
    fun addPoint(x: Double, y: Double) = apply {
        points.add(createPoint(x, y))
    }

    /**
     * Add points to the path. Values are relative coordinates (in range [0f..1f]).
     */
    fun addPoints(points: List<Pair<Double, Double>>) = apply {
        this.points += points.map { (x, y) -> createPoint(x, y) }
    }

    /**
     * Starts a new ring: the points added next form a separate closed outline, such as a hole
     * in a filled area. Rings are drawn with the even-odd rule, so a ring inside another is
     * left unfilled.
     */
    fun newRing() = apply {
        if (points.isNotEmpty() && ringStarts.lastOrNull() != points.size) ringStarts.add(points.size)
    }

    private fun createPoint(x: Double, y: Double): Point {
        return Point(x * fullWidth, y * fullHeight).also {
            updateBoundingBox(it.x, it.y)
        }
    }

    private fun updateBoundingBox(x: Double, y: Double) {
        xMin = xMin?.coerceAtMost(x) ?: x
        xMax = xMax?.coerceAtLeast(x) ?: x
        yMin = yMin?.coerceAtMost(y) ?: y
        yMax = yMax?.coerceAtLeast(y) ?: y
    }

    fun build(): PathData? {
        /* If there is only one point, the path has no sense */
        if (points.size < 2) return null

        val _xMin = xMin
        val _xMax = xMax
        val _yMin = yMin
        val _yMax = yMax

        val bb = if (_xMin != null && _xMax != null && _yMin != null && _yMax != null) {
            Pair(Point(_xMin, _yMin), Point(_xMax, _yMax))
        } else return null

        /**
         * Make a defensive copy (see PathData doc). We don't want structural modifications to
         * [points] to be visible from the [PathData] instance. */
        return PathData(points.toList(), bb, ringStarts.filter { it < points.size }.toList())
    }
}

private fun generatePath(
    pathData: PathData,
    offset: Int,
    count: Int,
    epsilon: Double,
    x0: Int,
    y0: Int,
    onNewDecimatedPath: (decimatedPath: List<Point>) -> Unit
): Path {
    val p = Path()
    if (pathData.ringStarts.isNotEmpty()) {
        p.fillType = PathFillType.EvenOdd
        val bounds = listOf(0) + pathData.ringStarts + pathData.data.size
        for (r in 0 until bounds.size - 1) {
            val ring = pathData.data.subList(bounds[r], bounds[r + 1])
            if (ring.size < 2) continue
            val toDraw = if (epsilon > 0f) {
                runCatching { mutableListOf<Point>().also { ramerDouglasPeucker(ring, epsilon, it) } }.getOrElse { ring }
            } else ring
            for ((i, point) in toDraw.withIndex()) {
                if (i == 0) p.moveTo((point.x - x0).toFloat(), (point.y - y0).toFloat())
                else p.lineTo((point.x - x0).toFloat(), (point.y - y0).toFloat())
            }
            if (toDraw.size > 2) p.close()
        }
        return p
    }
    val subList = pathData.data.subList(offset, offset + count)
    val toRender = if (epsilon > 0f) {
        runCatching {
            val out = mutableListOf<Point>()
            ramerDouglasPeucker(subList, epsilon, out)
            onNewDecimatedPath(out)
            out
        }.getOrElse {
            subList
        }
    } else subList

    for ((i, point) in toRender.withIndex()) {
        if (i == 0) {
            p.moveTo((point.x - x0).toFloat(), (point.y - y0).toFloat())
        } else {
            p.lineTo((point.x - x0).toFloat(), (point.y - y0).toFloat())
        }
    }
    return p
}

internal fun makePathEffect(
    pattern: List<PatternItem>,
    strokeWidthPx: Float,
    scale: Float,
    density: Density
): PathEffect? {
    val data = makeIntervals(pattern, strokeWidthPx, scale, density) ?: return null
    return dashPathEffect(data.intervals, data.phase)
}

internal fun concatGap(pattern: List<PatternItem>): List<PatternItem> {
    return buildList {
        var gap = 0.dp
        for (item in pattern) {
            if (item is PatternItem.Gap) {
                gap += item.length
            } else {
                if (gap.value > 0f) {
                    add(PatternItem.Gap(gap))
                }
                gap = 0.dp
                add(item)
            }
        }
        if (gap.value > 0f) {
            add(PatternItem.Gap(gap))
        }
    }
}

internal fun makeIntervals(
    pattern: List<PatternItem>,
    strokeWidthPx: Float,
    scale: Float,
    density: Density
): DashPathEffectData? {
    if (pattern.isEmpty()) return null

    // First, concat gaps
    val concat = concatGap(pattern)

    var phase = 0f
    val firstItem = concat.firstOrNull() ?: return null
    val trimmed = if (firstItem is PatternItem.Gap) {
        phase = with(density) { firstItem.length.toPx() }
        /* If first item is a gap, remember it as phase and move it to then end of the pattern and
         * re-concat since the original last item may also be a gap. */
        concatGap(concat.subList(1, concat.size) + firstItem)
    } else {
        concat
    }

    // If the pattern only contained a gap, ignore the pattern
    if (trimmed.isEmpty()) return null

    fun MutableList<Float>.addOffInterval(prev: PatternItem) {
        if (prev is PatternItem.Gap) {
            add((strokeWidthPx + with(density) { prev.length.toPx() }) / scale)
        } else {
            add(strokeWidthPx / scale)
        }
    }

    val intervals: FloatArray = buildList {
        var previousItem: PatternItem? = null
        // At this stage, trimmed starts either with a Dot or a Dash
        for (item in trimmed) {
            val toAdd = when (item) {
                is PatternItem.Dash -> with(density) { item.length.toPx() } / scale
                PatternItem.Dot -> 1f
                is PatternItem.Gap -> null
            }

            if (toAdd != null) {
                /* If previous item isn't null, then we're adding a value at an odd index */
                previousItem?.also { prev ->
                    addOffInterval(prev)
                }
                add(toAdd)
            }
            previousItem = item
        }

        previousItem?.also { prev ->
            addOffInterval(prev)
        }
    }.toFloatArray()

    return DashPathEffectData(intervals, phase)
}

internal class DashPathEffectData(val intervals: FloatArray, val phase: Float)

/** Draws many points in one call, each as a dot shaped by the paint's stroke width and cap. */
internal expect fun androidx.compose.ui.graphics.Canvas.drawRoundPoints(points: FloatArray, paint: Paint)
