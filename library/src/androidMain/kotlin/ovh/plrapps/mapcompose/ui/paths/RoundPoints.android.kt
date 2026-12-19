package ovh.plrapps.mapcompose.ui.paths

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint

/** Draws every point in one platform call, where Compose would make one call per point. */
internal actual fun Canvas.drawRoundPoints(points: FloatArray, paint: Paint) {
    nativeCanvas.drawPoints(points, paint.nativePaint)
}
