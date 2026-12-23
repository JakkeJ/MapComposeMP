package ovh.plrapps.mapcompose.ui.paths

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.ceil

/** The longest side of a fade's image, in its own pixels; it is smooth, so it scales up well. */
private const val FADE_IMAGE_SIZE = 768

/** How many image pixels at full strength surround a fade, so it meets the solid colour round it. */
private const val FADE_IMAGE_MARGIN = 4

/** The fewest and most steps a fade is drawn in. */
private const val FADE_MIN_STEPS = 16
private const val FADE_MAX_STEPS = 128

/**
 * A fade drawn once into an image, so showing it costs one image and one shape however smooth it is.
 *
 * @property image the colour around the outline, clear inside it and at full strength at the image's rim
 * @property bounds where the image goes, in map pixels
 * @property outline the outline in map pixels
 * @property around everything beyond the image, overlapping its rim, to fill with the solid colour
 */
internal class FadeImage(val image: ImageBitmap, val bounds: Rect, val outline: Path, val around: Path)

/**
 * Draws a fade into an image: bands around the outline from the widest to the narrowest, each
 * weaker than the last, so the strength follows the distance to the outline on every side.
 *
 * @param points the outline's corners in relative coordinates, each from 0 to 1
 * @param relativeDistance how far out the colour is at its strongest, as a share of the map's width
 * @param color the colour, drawn here at full strength
 * @param width the map's full width in pixels
 * @param height the map's full height in pixels
 */
internal fun buildFadeImage(points: List<Pair<Double, Double>>, relativeDistance: Double, color: Color, width: Float, height: Float): FadeImage {
    val corners = points.map { (x, y) -> Offset((x * width).toFloat(), (y * height).toFloat()) }
    val left = corners.minOf { it.x }
    val top = corners.minOf { it.y }
    val right = corners.maxOf { it.x }
    val bottom = corners.maxOf { it.y }
    val distance = (relativeDistance * width).toFloat().coerceAtLeast(1f)
    val pixel = (maxOf(right - left, bottom - top) + 2 * distance) / (FADE_IMAGE_SIZE - 2 * FADE_IMAGE_MARGIN)
    val margin = distance + FADE_IMAGE_MARGIN * pixel
    val columns = ceil((right - left + 2 * margin) / pixel).toInt()
    val rows = ceil((bottom - top + 2 * margin) / pixel).toInt()
    val bounds = Rect(Offset(left - margin, top - margin), Size(columns * pixel, rows * pixel))

    val small = Path().apply {
        corners.forEachIndexed { i, p ->
            val x = (p.x - bounds.left) / pixel
            val y = (p.y - bounds.top) / pixel
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val image = ImageBitmap(columns, rows)
    val canvas = Canvas(image)
    val paint = Paint().apply {
        blendMode = BlendMode.Src
        this.color = color.copy(alpha = 1f)
    }
    canvas.drawRect(0f, 0f, columns.toFloat(), rows.toFloat(), paint)
    paint.style = PaintingStyle.Stroke
    paint.strokeJoin = StrokeJoin.Round
    val steps = ceil(distance / pixel).toInt().coerceIn(FADE_MIN_STEPS, FADE_MAX_STEPS)
    for (step in steps downTo 1) {
        val t = (step - 0.5f) / steps
        paint.color = color.copy(alpha = t * t * (3 - 2 * t))
        paint.strokeWidth = 2 * distance / pixel * step / steps
        canvas.drawPath(small, paint)
    }
    paint.style = PaintingStyle.Fill
    paint.blendMode = BlendMode.Clear
    canvas.drawPath(small, paint)
    image.prepareToDraw()

    val outline = Path().apply {
        corners.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        close()
    }
    val reach = 10 * maxOf(width, height)
    val overlap = pixel * FADE_IMAGE_MARGIN / 2
    val around = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(-reach, -reach, width + reach, height + reach))
        addRect(bounds.deflate(overlap))
    }
    return FadeImage(image, bounds, outline, around)
}
