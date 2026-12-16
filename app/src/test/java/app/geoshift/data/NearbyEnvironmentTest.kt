package app.geoshift.data

import app.geoshift.core.Geo
import app.geoshift.core.GnssProfile
import app.geoshift.core.LatLon
import org.junit.Assert.*
import org.junit.Test

class NearbyEnvironmentTest {
    private val target = LatLon(31.21, 121.45)
    private val ap = ScannedWifi("楼下", "2c:70:4f:01:80:60", -50, 2412)
    private val cell = ScannedCell("LTE", "460", "00", 321L, 75, 82, 1850, registered = true)
    private val source = EnvironmentRecord("43", "43 栋", Geo.move(target, 40.0, 90.0), 100L,
        cells = listOf(cell), wifi = listOf(ap, ap), gnss = GnssProfile(visibleSatellites = 9))

    @Test fun nearestValidFirstWithNewerTieBreakAndReplayCounts() {
        val records = listOf(source.copy(id = "far", position = Geo.move(target, 75.0, 0.0)),
            source, source.copy(id = "new", createdAt = 101L),
            EnvironmentRecord("empty", "", target),
            EnvironmentRecord("bad", "", target, wifi = listOf(ap.copy(bssid = "invalid"))),
            EnvironmentRecord("nr", "", target, cells = listOf(cell.copy(type = "NR"))))
        val nearby = nearbyEnvironments(target, records, 28)
        assertEquals(listOf("new", "43", "far"), nearby.map { it.record.id })
        assertEquals(40.0, nearby.first().metres, 0.01)
        assertEquals(1, nearby.first().wifi)
        assertEquals(1, nearby.first().cells)
        assertEquals("nr", nearbyEnvironments(target, records, 35).first().record.id)
    }

    @Test fun borrowingUsesDestinationAndPreservesCaptureAndNormalReplay() {
        val cells = buildSimCells(source.cells, 35)
        val wifi = buildSimWifiScan(source.wifi)
        val borrowed = applyEnvironmentRuntime(Runtime(mode = SimMode.ROUTE), source, cells,
            primaryWifi(wifi), wifi, 12L, target)
        assertEquals(target, borrowed.position)
        assertEquals(SimMode.POINT, borrowed.mode)
        assertTrue(borrowed.enabled && borrowed.cellEnabled && borrowed.wifiEnabled)
        assertEquals(source.gnss, borrowed.gnssProfile)
        assertEquals(321L, borrowed.cells.single().cid)
        assertEquals(ap.bssid, borrowed.wifiScan.single().bssid)
        val normal = applyEnvironmentRuntime(borrowed, source, cells, primaryWifi(wifi), wifi, 13L)
        assertEquals(Geo.move(target, 40.0, 90.0), normal.position)
        assertEquals("43 栋", normal.environmentName)
    }

    @Test fun satelliteOnlyDoesNotKeepPreviousRadioState() {
        val onlySky = source.copy(cells = emptyList(), wifi = emptyList())
        val records = (1..15).map { onlySky.copy(id = it.toString()) }
        assertEquals(10, nearbyEnvironments(target, records, 35).size)
        val prev = Runtime(enabled = true, wifiEnabled = true, cellEnabled = true,
            wifiScan = buildSimWifiScan(source.wifi), cells = buildSimCells(source.cells, 35))
        val applied = applyEnvironmentRuntime(prev, onlySky, emptyList(), null, emptyList(), 14L, target)
        assertFalse(applied.cellEnabled || applied.wifiEnabled)
        assertTrue(applied.cells.isEmpty() && applied.wifiScan.isEmpty())
        assertEquals(onlySky.gnss, applied.gnssProfile)
        assertEquals(target, applied.position)
    }
}
