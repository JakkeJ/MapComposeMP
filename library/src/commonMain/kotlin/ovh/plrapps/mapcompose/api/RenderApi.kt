@file:Suppress("unused")

package ovh.plrapps.mapcompose.api

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import ovh.plrapps.mapcompose.ui.state.MapFade
import ovh.plrapps.mapcompose.ui.state.MapMask
import kotlinx.coroutines.launch
import ovh.plrapps.mapcompose.core.ColorFilterProvider
import ovh.plrapps.mapcompose.ui.state.MapState

/**
 * Reloads all tiles.
 */
fun MapState.reloadTiles() {
    scope.launch {
        tileCanvasState.forgetTiles()
        renderVisibleTilesThrottled()
    }
}

/**
 * Controls the fade-in effect of tiles. Provided speed should be in the range [0.01f, 1.0f].
 * Values below 0.04f aren't recommended (can cause blinks), the default is 0.07f.
 * A [speed] of 1f effectively disables the fade-in effect.
 */
fun MapState.setFadeInSpeed(speed: Float) {
    scope.launch {
        tileCanvasState.alphaTick = speed
    }
}

/**
 * Disables the fade-in effect of tiles.
 */
fun MapState.disableFadeIn() {
    scope.launch {
        tileCanvasState.alphaTick = 1f
    }
}

/**
 * Applies a [ColorFilter] for each tile. A different [ColorFilter] can be applied depending on the
 * coordinate of tiles.
 * This change triggers a re-composition (effects are immediately visible).
 */
fun MapState.setColorFilterProvider(provider: ColorFilterProvider) {
    tileCanvasState.colorFilterProvider = provider
}

/**
 * Sets the background color visible before tiles are loaded or when the canvas outside of the
 * map area is in view.
 */
fun MapState.setMapBackground(color: Color) {
    mapBackground = color
}

/**
 * Covers everything outside an outline in one colour, over all paths and circles, so only what
 * lies inside it shows. Markers stay on top.
 *
 * @param points the outline's corners in relative coordinates, each from 0 to 1; null to show everything
 * @param color what to cover the outside with, usually the colour behind the map
 */
fun MapState.setMapMask(points: List<Pair<Double, Double>>?, color: Color) {
    mapMask = points?.takeIf { it.size >= 3 }?.let { MapMask(it, color) }
}

/**
 * Fades the map into one colour outside an outline: nothing changes at the outline itself, and
 * the colour grows stronger further out until it is at full strength, from where it goes on in
 * every direction, past the map's own edges too. Markers stay on top.
 *
 * @param points the outline's corners in relative coordinates, each from 0 to 1; null for no fade
 * @param relativeDistance how far outside the outline the colour is at full strength, as a share
 * of the map's full width
 * @param color the colour faded into; its alpha is how strong it gets
 * @param zIndex where the fade is drawn among paths and circles; those with a higher z-index are not faded
 * @param kept the ids of paths and circle layers below the fade that stay visible outside the outline
 */
fun MapState.setMapFade(
    points: List<Pair<Double, Double>>?,
    relativeDistance: Double = 0.0,
    color: Color = Color.Black,
    zIndex: Float = 0f,
    kept: Set<String> = emptySet(),
) {
    mapFade = points?.takeIf { it.size >= 3 }?.let { MapFade(it, relativeDistance, color, zIndex, kept) }
}

/**
 * Controls whether Bitmap filtering is enabled when drawing tiles. This is enabled by default.
 * Disabling it is useful to achieve nearest-neighbor scaling, for cases when the art style of the
 * displayed image benefits from it.
 * @see [android.graphics.Paint.setFilterBitmap]
 */
fun MapState.setBitmapFilteringEnabled(enabled: Boolean) {
    setBitmapFilteringEnabled { enabled }
}

/**
 * A version of [setBitmapFilteringEnabled] which allows for dynamic control of bitmap filtering
 * depending on the current [MapState].
 */
fun MapState.setBitmapFilteringEnabled(predicate: (state: MapState) -> Boolean) {
    isFilteringBitmap = { predicate(this) }
}

/**
 * Virtually increase the size of the screen by a padding in pixel amount.
 * With the appropriate value, this can be used to produce a seamless tile loading effect.
 *
 * @param padding in pixels
 */
fun MapState.setPreloadingPadding(padding: Int) {
    scope.launch {
        preloadingPadding = padding.coerceAtLeast(0)
        renderVisibleTilesThrottled()
    }
}

/**
 * The magnifying factor alters the level at which tiles are picked for a given scale. By default,
 * the level immediately higher (in index) is picked, to avoid sub-sampling. This corresponds to a
 * magnifying factor of 0. The value 1 will result in picking the current level at a given scale,
 * which will be at a relative scale between 1.0 and 2.0
 */
fun MapState.setMagnifyingFactor(factor: Int) {
    scope.launch {
        visibleTilesResolver.magnifyingFactor = factor
        renderVisibleTilesThrottled()
    }
}
