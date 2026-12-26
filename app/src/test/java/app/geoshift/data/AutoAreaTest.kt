package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.data.net.AreaResult
import org.junit.Assert.*
import org.junit.Test

class AutoAreaTest {
    private val point = LatLon(20.0, 40.0)
    private val auto = AutoArea()
    private val wifi = AreaResult(wifi = listOf(ScannedWifi("lab", "00:12:34:56:78:90", -65, 5180)))
    private val cell = AreaResult(cells = listOf(ScannedCell("LTE", "460", "00", 12L, 3, registered = true)))

    @Test fun offAndClearedSourcesMakeNoRequests() {
        val before = Runtime()
        repeat(2) {
            assertTrue(auto.enabled.value.isEmpty())
            assertSame(before, auto.prepare(point, 35) { _, _, _, _ -> error("unexpected") }(before))
            auto.configure(false, true, key = "test")
            auto.clear()
        }
    }

    @Test fun bothSourcesQueriedOnceBeforeApplying() {
        auto.configure(false, true, key = "cell")
        auto.configure(true, true, "user", "wifi")
        val calls = mutableListOf<String>()
        val apply = auto.prepare(point, 35) { p, isWifi, name, key ->
            assertEquals(point, p)
            calls += name + key
            if (isWifi) wifi else cell
        }
        val next = apply(Runtime())
        assertEquals(listOf("cell", "userwifi"), calls)
        assertTrue(next.cellEnabled && next.wifiEnabled)
        assertEquals("lab", next.wifi?.ssid)
        assertEquals(12L, next.cells.single().cid)
    }

    @Test fun failedSecondSourceAbortsAndDoesNotLeakCredentials() {
        auto.configure(true, true, "user", "wifi")
        auto.configure(false, true, key = "secret")
        val error = runCatching { auto.prepare(point, 35) { _, w, _, key -> if (w) wifi else error(key) } }.exceptionOrNull()
        assertTrue(error is UserError)
        assertFalse(error!!.message.orEmpty().contains("secret"))
    }

    @Test fun cancellationAndEmptyDataBlockStart() {
        auto.configure(false, true, key = "test")
        val apply = auto.prepare(point, 35) { _, _, _, _ -> cell }
        auto.cancel()
        assertTrue(runCatching { apply(Runtime()) }.exceptionOrNull() is UserError)
        assertTrue(runCatching { auto.prepare(point, 35) { _, _, _, _ -> AreaResult() } }.exceptionOrNull() is UserError)
        auto.configure(false, false)
        assertTrue(auto.enabled.value.isEmpty())
    }

    @Test fun rejectsInvalidWifiName() {
        assertTrue(runCatching { auto.configure(true, true, "bad:name", "test") }.exceptionOrNull() is UserError)
        assertTrue(auto.enabled.value.isEmpty())
    }
}
