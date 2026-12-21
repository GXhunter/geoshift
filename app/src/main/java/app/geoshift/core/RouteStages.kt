package app.geoshift.core

import kotlinx.serialization.Serializable

/** End of a section as a percentage of one leg, with its cruise speed and optional stop. */
@Serializable
data class RouteStage(val end: Int, val kmh: Double, val seconds: Int = 0)

fun validStages(stages: List<RouteStage>): Boolean =
    stages.size <= 20 && stages.all { it.end in 1..100 && it.kmh in 0.1..3600.0 &&
        it.seconds in 0..3600 && (it.end != 100 || it.seconds == 0) } &&
        stages.zipWithNext().all { (a, b) -> a.end < b.end }

fun parseStages(text: String): List<RouteStage>? {
    if (text.isBlank()) return emptyList()
    val stages = text.replace('；', ';').split(';').map { row ->
        val parts = row.trim().replace('，', ',').split(',').map { it.trim() }
        if (parts.size != 3) return null
        RouteStage(parts[0].toIntOrNull() ?: return null, parts[1].toDoubleOrNull() ?: return null,
            parts[2].toIntOrNull() ?: return null)
    }
    return stages.takeIf(::validStages)
}
