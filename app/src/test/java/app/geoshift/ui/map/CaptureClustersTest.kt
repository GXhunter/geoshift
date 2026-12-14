package app.geoshift.ui.map

import app.geoshift.core.LatLon
import app.geoshift.data.EnvironmentRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureClustersTest {
    private fun points(count: Int) = List(count) {
        EnvironmentRecord("$it", "Point $it", LatLon(31.23, 121.47))
    }

    @Test fun denseCollectionPreservesSelectedPointsAndTotal() {
        val records = points(5000)
        val markers = captureMarkers(records, setOf("0", "43"), 12)
        assertEquals(4998, markers.first().count)
        assertEquals("1", markers.first().record.id)
        assertEquals(listOf("0", "43"), markers.filter { it.count == 1 }.map { it.record.id })
        assertEquals(records.size, markers.sumOf { it.count })
    }

    @Test fun smallCollectionsAndCloseZoomKeepIndividualMarkers() {
        for ((size, zoom) in listOf(39 to 5, 40 to 18)) {
            val records = points(size)
            assertEquals(records.map { CaptureMarker(it) }, captureMarkers(records, emptySet(), zoom))
        }
    }

    @Test fun distantPointsStaySeparate() {
        val records = points(40) + EnvironmentRecord("north", "North", LatLon(89.0, 121.47))
        assertEquals(listOf(40, 1), captureMarkers(records, emptySet(), 10).map { it.count })
    }

    @Test fun highZoomBoundsCrossDatelineAndDenseMarkersStaySelectable() {
        val west = LatLon(10.0, -179.999)
        val east = LatLon(10.0, 179.999)
        val corners = listOf(west, east).flatMap { listOf(it.copy(lat = 10.1), it.copy(lat = 9.9)) }
        val all = points(5000).map { it.copy(position = west) }
        assertEquals(all, inView(all + points(40), LatLon(10.0, 180.0), corners, 18))
        val markers = captureMarkers(all, setOf("1"), 18)
        assertEquals(listOf(4999, 1), markers.map { it.count })
    }
}
