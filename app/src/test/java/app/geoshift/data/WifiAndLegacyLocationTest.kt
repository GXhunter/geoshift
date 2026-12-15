package app.geoshift.data

import app.geoshift.core.RadioSignal
import app.geoshift.core.SimConfig
import org.junit.Assert.*
import org.junit.Test

class WifiAndLegacyLocationTest {
    private val mac = "2c:70:4f:01:80:60"
    private val wcdma = ScannedCell("WCDMA", "460", "01", 321, null, null, 10688, -80, true)

    @Test fun hiddenPresetKeepsEmptySsidAndGetsDisplayName() {
        val ap = editedWifi(null, "", mac, 2437, "ax", -48)
        assertEquals("隐藏网络 · 80:60", wifiPresetName("", ap.ssid, ap.bssid))
        val preset = WifiPreset("id", "测试", "", mac, scan = ap)
        val spec = wifiGroup(listOf(preset)).single()
        assertEquals("", SimConfig.decode(SimConfig(wifi = spec).encode()).wifi!!.ssid)
        assertThrows(UserError::class.java) { Validate.wifi("", "") }
        assertThrows(UserError::class.java) { Validate.wifi("中".repeat(11), mac) }
    }

    @Test fun manualRangeAndOriginalMeasurements() {
        for (rssi in listOf(0, -19, -101)) {
            assertThrows(UserError::class.java) { editedWifi(null, "Lab", mac, 2437, "ax", rssi) }
        }
        for (rssi in listOf(-100, -20)) assertEquals(rssi, editedWifi(null, "", mac, 2437, "ax", rssi).rssi)
        val scanned = ScannedWifi("Lab", mac, -105, 2437)
        assertEquals(scanned, editedWifi(scanned, "Lab", mac, 2437, null, -105))
        val old = Validate.wifiScanSpec("", mac, 0, 2437)!!
        assertEquals(-48, old.rssi)
        assertTrue(RadioSignal.wifiRssi(old, 1, 2000) < -20)
    }

    @Test fun highChannelsWarnWithoutLosingExistingWidth() {
        for (ch in 1..13) {
            val p = WifiPlan(channel = ch, width = 40)
            assertEquals(ch >= 10, p.recommend20)
            assertEquals(1, p.radio().width)
            assertEquals(p, WifiPlan.from(ScannedWifi("", mac, -48, p.frequency, p.radio())))
        }
    }

    @Test fun wifi4CannotSaveSaeOrDowngradeToOpen() {
        for (keys in listOf(setOf(WifiAuth.WPA3), setOf(WifiAuth.WPA2, WifiAuth.WPA3))) {
            val p = WifiPlan(auth = keys).tune(standard = 4)
            assertEquals(setOf(WifiAuth.WPA2), p.auth)
            assertEquals(p, p.toggle(WifiAuth.WPA3))
            assertFalse(p.radio().capabilities!!.contains("SAE"))
            assertThrows(UserError::class.java) { p.copy(auth = keys).radio() }
        }
        assertTrue(WifiPlan(auth = emptySet()).tune(standard = 4).auth.isEmpty())
    }

    @Test fun roamingOptionsRoundTripIndependently() {
        for (k in listOf(true, false)) for (v in listOf(true, false)) {
            val plan = WifiPlan(neighborReport = k, bssTransition = v)
            val ap = ScannedWifi("", mac, -48, plan.frequency, plan.radio())
            val cfg = SimConfig.decode(SimConfig(wifiScan = buildSimWifiScan(listOf(ap))).encode())
            val radio = cfg.wifiScan.single().radio!!
            assertEquals(plan, WifiPlan.from(ap.copy(radio = radio)))
            assertEquals(k, radio.roamingElements().any { it.first == 70 })
            assertEquals(v, radio.roamingElements().any { it.first == 127 })
            assertTrue(plan.tune(standard = 4).radio().roamingElements().isEmpty())
        }
    }

    @Test fun legacyReadingsOnlyFillMissingFields() {
        val full = listOf(wcdma).withLegacyLocation(75, 321, 82).single()
        assertEquals(wcdma.copy(area = 75, pci = 82), full)
        assertEquals(full, listOf(full.copy(cid = null)).withLegacyLocation(75, 321, 82).single())
        assertEquals(full, listOf(full).withLegacyLocation(76, 321, 83).single())
        val lte = wcdma.copy(type = "LTE", pci = 211)
        assertEquals(lte.copy(area = 75), listOf(lte).withLegacyLocation(75, 321, 0).single())
    }

    @Test fun legacyNeverAddsCellsOrCrossesSubscriptions() {
        for (rows in listOf(emptyList(), listOf(wcdma.copy(registered = false)),
            listOf(wcdma.copy(type = "NR")), listOf(wcdma.copy(cid = 322)),
            listOf(wcdma, wcdma.copy(mnc = "11")))) {
            assertEquals(rows, rows.withLegacyLocation(75, 321, 82))
        }
    }
}
