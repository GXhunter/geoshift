package app.geoshift.core

import kotlin.math.*

enum class CoordinateSystem(val label: String) {
    WGS("WGS-84"), GCJ("GCJ-02"), BD("BD-09");

    fun display(point: LatLon): LatLon = when (this) {
        WGS -> point
        GCJ -> Geo.wgsToGcj(point)
        BD -> {
            val (y, x) = Geo.wgsToGcj(point)
            val r = hypot(x, y) + 0.00002 * sin(y * X_PI)
            val theta = atan2(y, x) + 0.000003 * cos(x * X_PI)
            LatLon(r * sin(theta) + 0.006, r * cos(theta) + 0.0065)
        }
    }

    fun toWgs(point: LatLon): LatLon? {
        if (!point.valid) return null
        return when (this) {
            WGS -> point
            GCJ -> Geo.gcjToWgs(point)
            BD -> {
                val y = point.lat - 0.006
                val x = point.lon - 0.0065
                val r = hypot(x, y) - 0.00002 * sin(y * X_PI)
                val theta = atan2(y, x) - 0.000003 * cos(x * X_PI)
                LatLon(r * sin(theta), r * cos(theta)).takeIf { it.valid }?.let(Geo::gcjToWgs)
            }
        }
    }

    companion object {
        private const val X_PI = PI * 3000 / 180
        fun prefix(query: String) = entries.firstOrNull {
            query.startsWith(it.label, true) || query.startsWith(it.label.replace("-", ""), true)
        }
    }
}
