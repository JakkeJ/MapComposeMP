package ovh.plrapps.mapcompose.ui.state

import androidx.compose.ui.graphics.Color

/**
 * An outline outside which the map fades into one colour.
 *
 * @property points the outline's corners in relative coordinates, each from 0 to 1
 * @property relativeDistance how far outside the outline the colour is at its strongest, as a
 * share of the map's full width
 * @property color the colour faded into; its alpha is how strong it gets
 * @property zIndex where the fade is drawn among paths and circles: those below it fade
 * @property kept the ids of paths and circle layers shown at full strength outside the outline too
 */
internal data class MapFade(
    val points: List<Pair<Double, Double>>,
    val relativeDistance: Double,
    val color: Color,
    val zIndex: Float,
    val kept: Set<String>,
)
