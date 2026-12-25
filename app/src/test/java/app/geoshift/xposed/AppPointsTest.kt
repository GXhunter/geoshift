package app.geoshift.xposed

import app.geoshift.core.*
import org.junit.Assert.*
import org.junit.Test

class AppPointsTest {
    private val a = LatLon(10.0, 20.0)
    private val b = LatLon(-10.0, -20.0)
    private val config = SimConfig(active = true, selectedOnly = true, packages = listOf("test.a", "test.b", "test.c"),
        route = RouteAnchor("main"), speed = 5.0, appPoints = mapOf("test.a" to a, "test.b" to b),
        resolvedElevation = 40.0, routeElevations = listOf(10, 20))

    @Test fun distinctPointsSurviveTransportAndDoNotFollowMainRoute() {
        val c = SimConfig.decode(config.encode())
        val first = c.forPackage("test.a")
        assertEquals(a, first.position)
        assertEquals(b, c.forPackage("test.b").position)
        assertNull(first.route)
        assertEquals(0.0, first.speed, 0.0)
        assertTrue(first.routeElevations.isEmpty())
        assertNull(first.resolvedElevation)
        assertSame(c, c.forPackage("test.c"))
        assertEquals("main", c.route?.routeId)
    }

    @Test fun scopeLeavesUnselectedAppsAloneAndRetainsMainForUnassigned() {
        assertNull(AppScope.scoped(config, 12345, "test.outside"))
        assertEquals(a, AppScope.scoped(config, 12345, "test.a")?.position)
        assertSame(config, AppScope.scoped(config, 12345, "test.c"))
    }

    @Test fun ignoresStaleInvalidAndDisabledAssignments() {
        for (c in listOf(config.copy(selectedOnly = false), config.copy(packages = emptyList()),
            config.copy(appPoints = mapOf("test.a" to LatLon(92.0, 2.0))), SimConfig.decode("{}"))) {
            assertSame(c, c.forPackage("test.a"))
            assertSame(c, c.forPackage(null))
        }
    }
}
