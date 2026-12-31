package app.geoshift.data

import app.geoshift.core.LatLon
import app.geoshift.core.SimConfig
import app.geoshift.core.WifiSpec
import org.junit.Assert.*
import org.junit.Test

class EnvironmentControlsTest {
    @Test fun reorderOnlyChangesSlotsInSelectedFolder() {
        fun row(id: String, folder: String) = EnvironmentRecord(id, id, LatLon(30.0, 120.0), folder = folder)
        var saved = listOf(row("a", "A"), row("x", ""), row("b", "A"), row("y", ""), row("c", "A"))
        val records = RecordList(object : RecordStorage<EnvironmentRecord> {
            override fun readAll() = saved
            override fun writeAll(list: List<EnvironmentRecord>) { saved = list }
        })
        records.loadFromDisk()
        fun checkOrder(ids: String) {
            assertEquals(ids, saved.joinToString("") { it.id })
            assertEquals(saved, records.items.value)
        }
        records.move("c", "A")
        checkOrder("cxayb")
        records.move("c", "A", targetId = "b")
        checkOrder("axbyc")
        records.move("b", "A", delta = -1)
        checkOrder("bxayc")
        records.move("x", "", delta = 1)
        checkOrder("byaxc")
        records.move("c", "A", targetId = "x")
        checkOrder("byaxc")
        records.move("x")
        checkOrder("xbyac")
    }

    private val first = WifiSpec("Lab", "02:00:00:00:00:01")
    private val second = first.copy(bssid = "02:00:00:00:00:02")

    @Test fun scanOnlyDefaultAppliesToBothLoadingAndBorrowing() {
        val json = kotlinx.serialization.json.Json
        val legacy = json.decodeFromString(Settings.serializer(), "{}")
        assertTrue(legacy.connectEnvironmentWifi)
        val saved = json.encodeToString(Settings.serializer(), legacy.copy(connectEnvironmentWifi = false))
        val restored = json.decodeFromString(Settings.serializer(), saved)
        val env = EnvironmentRecord("1", "Lab", LatLon(30.0, 120.0))
        val scan = listOf(first, second)
        for (target in listOf(null, LatLon(31.0, 121.0))) {
            val result = applyEnvironmentRuntime(Runtime(wifi = second), env, emptyList(), first,
                scan, 1L, target, connectWifi = restored.connectEnvironmentWifi)
            assertNull(result.wifi)
            assertTrue(result.wifiEnabled)
            assertEquals(scan, result.wifiScan)
            assertEquals(target ?: env.position, result.position)
            assertEquals(second, result.withWifiConnection(second.bssid).wifi)
        }
    }

    @Test fun scanOnlyAndConnectionSelectionPreserveAllAccessPoints() {
        val scan = listOf(first, second)
        val r = Runtime(wifiEnabled = true, wifi = first, wifiScan = scan)
        val off = r.withWifiConnection(null)
        assertEquals(r.copy(wifi = null), off)
        val config = SimConfig(wifi = off.wifi, wifiScan = off.wifiScan)
        assertTrue(config.wifiOn)
        assertTrue(config.wifiScanOnly)
        assertFalse(SimConfig(active = true, hideEnvironment = true).wifiScanOnly)
        val selected = off.withWifiConnection(second.bssid)
        assertEquals(r.copy(wifi = second), selected)
        assertFalse(config.copy(wifi = selected.wifi).wifiScanOnly)
        assertEquals(listOf(first), Runtime(wifi = first).withWifiConnection(null).wifiScan)
    }

    @Test(expected = UserError::class)
    fun staleSelectionCannotConnectToMissingAccessPoint() {
        Runtime(wifiScan = listOf(first)).withWifiConnection(second.bssid)
    }
}
