package app.geoshift.data

import app.geoshift.core.Geo
import app.geoshift.core.LatLon

internal data class NearbyEnvironment(
    val record: EnvironmentRecord,
    val metres: Double,
    val cells: Int,
    val wifi: Int,
)

/** Count only replayable signals, stopping once the nearest ten usable records are found. */
internal fun nearbyEnvironments(target: LatLon, records: List<EnvironmentRecord>, sdk: Int): List<NearbyEnvironment> =
    records.asSequence()
        .filter { it.position.valid && (it.gnss != null || it.cells.isNotEmpty() || it.wifi.isNotEmpty()) }
        .map { it to Geo.distance(target, it.position) }
        .sortedWith(compareBy<Pair<EnvironmentRecord, Double>> { it.second }.thenByDescending { it.first.createdAt })
        .mapNotNull { (record, distance) ->
            val cells = buildSimCells(record.cells, sdk).size
            val wifi = buildSimWifiScan(record.wifi).size
            if (cells == 0 && wifi == 0 && record.gnss == null) null
            else NearbyEnvironment(record, distance, cells, wifi)
        }.take(10).toList()
