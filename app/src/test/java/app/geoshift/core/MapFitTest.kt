package app.geoshift.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.tan

class MapFitTest {
    private fun mercatorY(lat: Double): Double {
        val radians = Math.toRadians(lat)
        return (1 - ln(tan(radians) + 1 / kotlin.math.cos(radians)) / PI) / 2
    }

    @Test fun coincidentPointsUseMaxZoom() {
        val p = LatLon(39.9042, 116.4074)
        val fit = MapFit.fit(p, p, 1080.0, 1920.0, 48.0)
        assertEquals(p.lat, fit.center.lat, 1e-9)
        assertEquals(p.lon, fit.center.lon, 1e-9)
        assertEquals(18.0, fit.zoom, 0.0)
    }

    @Test fun horizontalPairIsWidthLimited() {
        val fit = MapFit.fit(LatLon(0.0, 0.0), LatLon(0.0, 0.01), 1000.0, 2000.0)
        assertEquals(0.0, fit.center.lat, 1e-9)
        assertEquals(0.005, fit.center.lon, 1e-9)
        val expected = log2(1000.0 / (256.0 * 0.01 / 360.0))
        assertEquals(expected, fit.zoom, 1e-6)
    }

    @Test fun verticalPairIsHeightLimited() {
        val fit = MapFit.fit(LatLon(0.0, 0.0), LatLon(0.01, 0.0), 2000.0, 1000.0)
        assertEquals(0.0, fit.center.lon, 1e-9)
        assertEquals(0.005, fit.center.lat, 1e-9)
        val expected = log2(1000.0 / (256.0 * abs(mercatorY(0.01) - mercatorY(0.0))))
        assertEquals(expected, fit.zoom, 1e-6)
    }

    @Test fun smallerViewportMeansSmallerZoom() {
        val a = LatLon(31.2304, 121.4737)
        val b = LatLon(31.2404, 121.4837)
        val large = MapFit.fit(a, b, 1200.0, 1200.0, 48.0)
        val small = MapFit.fit(a, b, 600.0, 600.0, 48.0)
        assertTrue("small=${small.zoom} should be below large=${large.zoom}", small.zoom < large.zoom)
    }

    @Test fun zoomIsClampedForFarAndNearPoints() {
        val far = MapFit.fit(LatLon(-80.0, -179.0), LatLon(80.0, 179.0), 1080.0, 800.0)
        assertEquals(3.0, far.zoom, 0.0)
        val near = MapFit.fit(LatLon(0.0, 0.0), LatLon(0.0, 0.000001), 4000.0, 4000.0)
        assertEquals(18.0, near.zoom, 0.0)
    }

    @Test fun datelineCentreStaysValid() {
        val fit = MapFit.fit(LatLon(0.0, 179.9), LatLon(0.0, -179.9), 1080.0, 800.0, 48.0)
        assertTrue("invalid centre ${fit.center}", fit.center.valid)
        assertTrue("expected centre near the date line, got ${fit.center.lon}", abs(fit.center.lon) > 179.0)
        assertTrue(fit.zoom in 3.0..18.0)
    }

    @Test fun mercatorSpanGrowsTowardsThePoles() {
        // The same latitude span needs a lower zoom near the pole because Mercator stretches it.
        val equator = MapFit.fit(LatLon(0.0, 0.0), LatLon(1.0, 0.0), 1000.0, 1000.0)
        val north = MapFit.fit(LatLon(60.0, 0.0), LatLon(61.0, 0.0), 1000.0, 1000.0)
        assertTrue("north=${north.zoom} should be below equator=${equator.zoom}", north.zoom < equator.zoom)
    }

    @Test fun paddingReducesZoom() {
        val a = LatLon(31.0, 121.0)
        val b = LatLon(31.02, 121.02)
        val tight = MapFit.fit(a, b, 1000.0, 1000.0, 0.0)
        val padded = MapFit.fit(a, b, 1000.0, 1000.0, 80.0)
        assertTrue(padded.zoom < tight.zoom)
    }

    @Test fun asymmetricEditorLeavesEndpointsVisible() {
        val a = LatLon(39.9, 116.4)
        val b = LatLon(39.92, 116.41)
        val fit = MapFit.fit(a, b, 240.0, 360.0, 20.0, centerShiftDp = 100.0)
        val scale = 256.0 * Math.pow(2.0, fit.zoom)
        val offsets = listOf(a,b).map { (mercatorY(it.lat) - mercatorY(fit.center.lat)) * scale }
        assertEquals(-100.0, offsets.average(), 1e-6)
        assertTrue(offsets.all { it in -260.01..60.01 })
    }
}
