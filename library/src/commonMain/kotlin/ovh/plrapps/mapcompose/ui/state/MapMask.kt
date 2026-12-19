package ovh.plrapps.mapcompose.ui.state

import androidx.compose.ui.graphics.Color

/**
 * An outline outside which the map is covered in one colour.
 *
 * @property points the outline's corners in relative coordinates, each from 0 to 1
 * @property color the colour the outside is covered with
 */
internal data class MapMask(val points: List<Pair<Double, Double>>, val color: Color)
