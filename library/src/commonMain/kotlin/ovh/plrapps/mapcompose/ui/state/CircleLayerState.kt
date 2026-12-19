package ovh.plrapps.mapcompose.ui.state

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.StrokeCap

/**
 * Many filled circles of one colour drawn together, such as the trees of a wood. Circles of
 * about the same size are kept together, so each size is drawn in one go.
 *
 * @property id the layer's identifier
 * @property sizes each size's radius in map pixels with its circles' centres, x and y in map
 * pixels one after the other
 * @property color the circles' colour
 * @property zIndex where the layer is drawn among paths: larger is on top
 * @property minRadiusPx the layer is not drawn while its largest circles would be smaller than
 * this on screen, in pixels
 */
internal class CircleLayerState(
    val id: String,
    val sizes: List<Pair<Float, FloatArray>>,
    val color: Color,
    val zIndex: Float,
    val minRadiusPx: Float = 0f,
) {
    /** The largest radius in the layer, in map pixels. */
    val largestRadius: Float = sizes.maxOfOrNull { it.first } ?: 0f

    /** Each size's box around its centres in map pixels, as left, top, right and bottom. */
    val boxes: List<FloatArray> = sizes.map { (_, points) ->
        val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in 0 until points.size / 2) {
            val x = points[2 * i]
            val y = points[2 * i + 1]
            if (x < box[0]) box[0] = x
            if (y < box[1]) box[1] = y
            if (x > box[2]) box[2] = x
            if (y > box[3]) box[3] = y
        }
        box
    }

    /** One paint for each size, drawing a point as a filled circle of that size. */
    val paints: List<Paint> = sizes.map { (radius, _) ->
        Paint().apply {
            style = PaintingStyle.Stroke
            strokeCap = StrokeCap.Round
            color = this@CircleLayerState.color
            strokeWidth = radius * 2
        }
    }
}
