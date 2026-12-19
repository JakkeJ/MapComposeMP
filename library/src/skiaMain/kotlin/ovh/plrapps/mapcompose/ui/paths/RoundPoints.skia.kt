package ovh.plrapps.mapcompose.ui.paths

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PointMode

/** Draws every point in one call: on Skia, Compose already hands the whole array over at once. */
internal actual fun Canvas.drawRoundPoints(points: FloatArray, paint: Paint) {
    drawRawPoints(PointMode.Points, points, paint)
}
