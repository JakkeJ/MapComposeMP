package ovh.plrapps.mapcompose.api

import androidx.compose.ui.graphics.Color
import ovh.plrapps.mapcompose.ui.state.CircleLayerState
import ovh.plrapps.mapcompose.ui.state.MapState
import kotlin.math.roundToInt

/** How many sizes circles of differing radii are grouped into, each drawn in one call. */
private const val CIRCLE_SIZE_STEPS = 8

/**
 * Adds a layer of filled circles of one colour, drawn in a few calls however many there are,
 * so thousands of trees cost little memory and draw quickly. Circles stay round at every zoom.
 *
 * @param id the layer's unique identifier; a layer with this id already is left as it is
 * @param centres each centre's relative x and y, from 0 to 1, one after the other
 * @param relativeRadius each circle's radius as a share of the map's full width, when [radii] is not given
 * @param color the circles' colour
 * @param zIndex where the layer is drawn among paths: larger is on top
 * @param radii each circle's own radius as a share of the map's full width, in the order of
 * [centres]; sizes are rounded to a few steps between the smallest and the largest
 * @param minRadiusPx the layer is not drawn while its largest circles would be smaller than this
 * on screen, in pixels, such as shadows too small to see when zoomed out
 */
fun MapState.addCircles(
    id: String,
    centres: DoubleArray,
    relativeRadius: Double,
    color: Color,
    zIndex: Float = 0f,
    radii: DoubleArray? = null,
    minRadiusPx: Float = 0f,
) {
    val layers = pathState.circleState
    if (id in layers) return
    val width = pathState.fullWidth
    val height = pathState.fullHeight
    val count = centres.size / 2
    val own = radii?.takeIf { it.size >= count && count > 0 }
    val smallest = own?.take(count)?.min() ?: relativeRadius
    val largest = own?.take(count)?.max() ?: relativeRadius
    val step = { k: Int ->
        if (own == null || largest <= smallest) 0
        else (((own[k] - smallest) / (largest - smallest)) * (CIRCLE_SIZE_STEPS - 1)).roundToInt()
    }
    val steps = IntArray(count) { step(it) }
    val sizes = steps.distinct().sorted().map { s ->
        val members = steps.indices.filter { steps[it] == s }
        val points = FloatArray(members.size * 2)
        members.forEachIndexed { i, k ->
            points[2 * i] = (centres[2 * k] * width).toFloat()
            points[2 * i + 1] = (centres[2 * k + 1] * height).toFloat()
        }
        val radius = if (own == null || largest <= smallest) largest
        else smallest + (largest - smallest) * s / (CIRCLE_SIZE_STEPS - 1)
        (radius * width).toFloat() to points
    }
    layers[id] = CircleLayerState(id, sizes, color, zIndex, minRadiusPx)
}

/** Removes a layer of circles; returns whether there was one with this id. */
fun MapState.removeCircles(id: String): Boolean = pathState.circleState.remove(id) != null

/** Whether a layer of circles with this id is on the map. */
fun MapState.hasCircles(id: String): Boolean = id in pathState.circleState
