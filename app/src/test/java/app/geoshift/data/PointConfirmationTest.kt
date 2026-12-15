package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.core.SimConfig
import org.junit.Assert.*
import org.junit.Test

class PointConfirmationTest {
    private val point = LatLon(31.23, 121.47)
    private val gps = PointConfirmation(point, 123L, Backend.MOCK)
    private val module = gps.copy(backend = Backend.XPOSED)

    @Test fun requiresFreshMockGpsNearTheTarget() {
        val near = point.copy(lat = point.lat + 0.00002)
        assertTrue(gps.gpsMatches(near, true, 101, 100))
        assertFalse(gps.gpsMatches(point, true, 99, 100))
        assertFalse(gps.gpsMatches(point, false, 101, 100))
        assertFalse(gps.gpsMatches(point.copy(lat = 31.24), true, 101, 100))
        assertFalse(module.gpsMatches(point, true, 101, 100))
    }

    @Test fun moduleMustEchoCurrentPointAndSession() {
        val c = SimConfig(active = true, noiseSeed = 123L, position = point, writtenAt = 100L)
        assertTrue(module.moduleMatches(c, 100))
        assertFalse(module.moduleMatches(c, 101))
        assertFalse(module.moduleMatches(null, 100))
        assertFalse(module.moduleMatches(c.copy(active = false), 100))
        assertFalse(module.moduleMatches(c.copy(noiseSeed = 122L), 100))
        assertFalse(module.moduleMatches(c.copy(position = point.copy(lon = 122.0)), 100))
        assertFalse(gps.moduleMatches(c, 100))
    }

    @Test fun stopMoveRouteAndRestartInvalidateReceipt() {
        val r = Runtime(enabled = true, noiseSeed = 123L, position = point)
        assertTrue(gps.current(r, Backend.MOCK))
        assertFalse(gps.current(r, Backend.XPOSED))
        for (next in listOf(r.copy(enabled = false), r.copy(positionSet = false), r.copy(mode = SimMode.ROUTE),
            r.copy(noiseSeed = 124L), r.copy(position = point.copy(lon = 122.0)))) {
            assertFalse(gps.current(next, Backend.MOCK))
        }
    }
}
