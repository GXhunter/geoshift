package app.geoshift.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.tan

/**
 * Fits two points into a map viewport measured in density-independent pixels.
 *
 * Map camera zoom is density-independent: at zoom 0 a 256-pixel tile covers the whole world,
 * so the viewport must be passed in dp rather than physical pixels.
 */
object MapFit {
    data class Result(val center: LatLon, val zoom: Double)

    private const val TILE_SIZE = 256.0
    private const val MAX_MERCATOR_LAT = 85.05112878
    private const val MIN_ZOOM = 3.0
    private const val MAX_ZOOM = 18.0

    fun fit(a: LatLon, b: LatLon, widthDp: Double, heightDp: Double, paddingDp: Double = 0.0, centerShiftDp: Double = 0.0): Result {
        val center = Geo.interpolate(a, b, 0.5)
        val availableWidth = (widthDp - paddingDp * 2).coerceAtLeast(1.0)
        val availableHeight = (heightDp - paddingDp * 2).coerceAtLeast(1.0)
        // Normalised Web-Mercator spans: x is linear in longitude, y is the Mercator projection.
        val dx = abs(Geo.turn(a.lon, b.lon)) / 360.0
        val dy = abs(mercatorY(a.lat) - mercatorY(b.lat))
        if (dx < 1e-12 && dy < 1e-12) return Result(center, MAX_ZOOM)
        val zoomX = if (dx < 1e-12) Double.POSITIVE_INFINITY else log2(availableWidth / (TILE_SIZE * dx))
        val zoomY = if (dy < 1e-12) Double.POSITIVE_INFINITY else log2(availableHeight / (TILE_SIZE * dy))
        val zoom = min(zoomX, zoomY).coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (centerShiftDp == 0.0) return Result(center, zoom)
        // Move the camera south to place the route above a taller bottom editor.
        val projected = (mercatorY(a.lat) + mercatorY(b.lat)) / 2.0
        val y = (projected + centerShiftDp / (TILE_SIZE * Math.pow(2.0, zoom))).coerceIn(0.0, 1.0)
        val lat = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(PI * (1.0 - 2.0 * y))))
        return Result(LatLon(lat, center.lon), zoom)
    }

    /** Web-Mercator y in 0..1 (0 = north pole edge), clamped to the usual tile limits. */
    private fun mercatorY(lat: Double): Double {
        val clamped = lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val radians = Math.toRadians(clamped)
        return (1 - ln(tan(radians) + 1 / kotlin.math.cos(radians)) / PI) / 2
    }
}
