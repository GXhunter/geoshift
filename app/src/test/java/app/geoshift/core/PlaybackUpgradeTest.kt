package app.geoshift.core

import org.junit.Assert.*
import org.junit.Test

class PlaybackUpgradeTest {
    private val points = listOf(LatLon(30.0, 115.0), LatLon(30.0, 115.1))

    @Test fun stageValidation() {
        assertEquals(emptyList<RouteStage>(), parseStages(""))
        assertEquals(2, parseStages("30，5，20；80,12,0")!!.size)
        for (invalid in listOf("0,10,0", "100,5,1", "40,NaN,0", "60,1,-1", "20,5,0;20,5,0", "80,5,0;40,5,0"))
            assertNull(parseStages(invalid))
    }

    @Test fun speedAndStopArePreservedInBothDirections() {
        val stages = listOf(RouteStage(50, 36.0, 10), RouteStage(100, 18.0))
        val plan = RoutePlan("test", points, stages)
        val v = 2.0
        val pace = plan.open.pace(v)
        val mid = plan.total / 2
        assertEquals(10.0, pace.at(mid / 2) * v, 1e-6)
        assertEquals(5.0, pace.at(mid * 1.5) * v, 1e-6)
        val arrival = pace.effort(mid, false)
        assertEquals(10.0, (pace.effort(mid) - arrival) / v, 1e-6)
        assertTrue(plan.waitingAt(Repeat.ONCE, v, arrival + 5, null))
        assertTrue(plan.waitingAt(Repeat.BOUNCE, v, 2 * pace.total - arrival - 5, null))
        for (mode in Repeat.entries) for (i in 0..250) {
            val distance = plan.total * i / 100
            assertEquals(distance, plan.distanceOf(mode, v, plan.effortOf(mode, v, distance)), 1e-4)
        }
    }

    @Test fun etaOnReturnAndFinish() {
        val plan = RoutePlan("test", points)
        val a = RouteAnchor("test", plan.total * 1.75, speed = 5.0, repeat = Repeat.BOUNCE)
        assertEquals(plan.total * 0.25, plan.remaining(a, true, 0).first, 1e-5)
        assertEquals(0L, plan.remaining(a.copy(repeat = Repeat.ONCE), true, 0).second)
    }

    @Test fun longRouteRenderingKeepsEndpointsAndFullPlayback() {
        val full = List(10000) { LatLon(31.0, 120.0 + it / 100000.0) }
        val plan = RoutePlan("long", full)
        val line = simplifyRoute(full, 800)
        assertTrue(line.size <= 800)
        assertEquals(full.first(), line.first())
        assertEquals(full.last(), line.last())
        assertEquals(10000, plan.open.points.size)
        assertSame(plan.contentHash, plan.contentHash)
        repeat(1000) { assertTrue(plan.live(RouteAnchor("long", speed = 5.0), false, it * 100L).point.valid) }
    }

    @Test fun coordinatesRoundTrip() {
        for (system in CoordinateSystem.entries) for (point in points) {
            assertTrue(Geo.distance(point, system.toWgs(system.display(point))!!) < 1)
            assertEquals(system, CoordinateSystem.prefix(system.label.lowercase() + " 30,115"))
            assertNull(system.toWgs(LatLon(100.0, 20.0)))
        }
    }
}
